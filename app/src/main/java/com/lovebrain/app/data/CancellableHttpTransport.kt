package com.lovebrain.app.data

import com.lovebrain.app.AppConfig
import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderFailureException
import com.lovebrain.app.model.ReplyFailureKind
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * 一次 HTTP 交换怎么在协程里发出去、怎么在协程被取消时真的断掉。
 *
 * 变化理由只有这一条：传输机制（超时档位、取消接线、状态码到异常的映射）变了才动这里。
 * 请求体的字段形状在 `OpenAiChatWire`，账单与用量在 `ApiUsageTracker`。
 *
 * 取消语义是这一层最要紧的约定：
 * - `cont.invokeOnCancellation { call.cancel() }` —— 协程取消即中断网络连接；
 * - 挂起函数**不接住** CancellationException，取消原样上抛，调用方自己区分
 *   "用户取消"与"真失败"（流式那一侧靠 `call.isCanceled()` 判，非流式靠重抛）。
 */
internal object CancellableHttpTransport {

    /** 非 2xx 错误体有界读取上限（4KB），避免异常大响应把整包读进内存再截断 */
    private const val MAX_ERROR_BODY_BYTES = 4096

    /**
     * 全局共享的唯一基础客户端：所有超时档位与连通性探测均从它 `newBuilder()` 派生，
     * 零开销复用同一 `ConnectionPool` 与 `Dispatcher`。
     * 仅配置连接与写超时、不覆盖 proxy（走系统默认 `ProxySelector.getDefault()`）。
     */
    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(AppConfig.CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
        .readTimeout(AppConfig.READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .writeTimeout(AppConfig.WRITE_TIMEOUT_SEC, TimeUnit.SECONDS)
        .build()

    private val clients = ConcurrentHashMap<Long, OkHttpClient>()

    /**
     * 按读超时档位从共享 [baseClient] 派生客户端并缓存（一个档位一颗，共享同一连接池与线程池）。
     *
     * 档位从哪来：`ProviderRequestConfig.streamReadTimeoutSec`——也就是该供应商配置的超时档位
     * （[com.lovebrain.app.GenerationTimeoutTier] 的有界白名单）。**这里能放开的只有读**：
     * 连接与写超时仍走固定常量，慢服务不该把"根本联系不上"拖成 300 秒。
     */
    fun client(readTimeoutSec: Long): OkHttpClient =
        clients.computeIfAbsent(readTimeoutSec) { sec ->
            baseClient.newBuilder()
                .readTimeout(sec, TimeUnit.SECONDS)
                .build()
        }

    /**
     * 流式客户端按**读超时档位**复用，与 [client] 共享同一 [baseClient] 派生缓存与连接池。
     */
    fun streamClient(readTimeoutSec: Long): OkHttpClient = client(readTimeoutSec)

    /**
     * 携带 HTTP 状态码的异常，供连通性探测区分 401/403/404/405/429/5xx 与其他错误。
     */
    class HttpCodeException(val code: Int, message: String) : Exception(message)

    /** 状态码 + 响应体 */
    data class CodeBody(val code: Int, val body: String)

    private sealed interface ExchangeOutcome<out T> {
        data class Success<T>(val value: T) : ExchangeOutcome<T>
        data class HttpError(val code: Int, val body: String) : ExchangeOutcome<Nothing>
        data class TransportError(val error: IOException) : ExchangeOutcome<Nothing>
    }

    internal fun readBoundedErrorBody(response: Response): String {
        val body = response.body ?: return ""
        return try {
            val peek = body.source().peek()
            peek.request(MAX_ERROR_BODY_BYTES.toLong())
            val available = minOf(peek.buffer.size, MAX_ERROR_BODY_BYTES.toLong())
            if (available <= 0L) "" else peek.buffer.readUtf8(available)
        } catch (_: Exception) {
            ""
        }
    }

    /**
     * `execute` 与 `executeWithCode` 的唯一执行收口：
     * - 协程取消自动 `call.cancel()`；
     * - OkHttp 4.12 进入 `onResponse` 前已置 `signalledCallback = true`，读体中途断流/超时不会回调 `onFailure`，
     *   因此 `onResponse` 读体必须 `try-catch` 兜底恢复协程，避免挂死至 300s 超时；
     * - 2xx 响应由 [mapSuccess] 在 `use` 块内消费并关闭；非 2xx 仅做有界读取，绝不先无界 `body.string()`。
     */
    private suspend fun <T> executeCall(
        client: OkHttpClient,
        request: Request,
        mapSuccess: (Response) -> T,
        mapHttpError: (code: Int, errBody: String) -> T,
        mapTransportError: (IOException) -> T
    ): T = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWith(runCatching { mapTransportError(e) })
                }
            }

            override fun onResponse(call: Call, response: Response) {
                val outcome: ExchangeOutcome<T> = try {
                    response.use { resp ->
                        if (resp.isSuccessful) {
                            ExchangeOutcome.Success(mapSuccess(resp))
                        } else {
                            ExchangeOutcome.HttpError(resp.code, readBoundedErrorBody(resp))
                        }
                    }
                } catch (e: Exception) {
                    ExchangeOutcome.TransportError(
                        e as? IOException ?: IOException("Failed to read HTTP response", e)
                    )
                }
                if (cont.isActive) {
                    val result = runCatching {
                        when (outcome) {
                            is ExchangeOutcome.Success -> outcome.value
                            is ExchangeOutcome.HttpError -> mapHttpError(outcome.code, outcome.body)
                            is ExchangeOutcome.TransportError -> mapTransportError(outcome.error)
                        }
                    }
                    cont.resumeWith(result)
                }
            }
        })
    }

    /**
     * 返回 HTTP 状态码 + body 的可取消请求执行。
     * 成功（2xx）返回 [CodeBody]；非 2xx 抛 [HttpCodeException]（携带状态码 + 有界 body 摘要）。
     * 网络失败抛原始 [IOException]。
     */
    suspend fun executeWithCode(client: OkHttpClient, request: Request): CodeBody =
        executeCall(
            client = client,
            request = request,
            mapSuccess = { resp -> CodeBody(resp.code, resp.body?.string() ?: "") },
            mapHttpError = { code, errBody -> throw HttpCodeException(code, errBody.take(200)) },
            mapTransportError = { e -> throw e }
        )

    /**
     * 可取消的异步请求执行。协程取消时自动 call.cancel()。
     * 非 2xx 一律翻成 [ProviderFailureException]（typed），不把英文原文甩给下游。
     */
    suspend fun execute(client: OkHttpClient, request: Request): String =
        executeCall(
            client = client,
            request = request,
            mapSuccess = { resp -> resp.body?.string() ?: "" },
            mapHttpError = { code, errBody ->
                when (code) {
                    401 -> throw ProviderFailureException(
                        ProviderFailure(
                            ReplyFailureKind.Auth,
                            "API Key 无效，请检查设置"
                        )
                    )
                    429 -> throw ProviderFailureException(
                        ProviderFailure(ReplyFailureKind.RateLimited)
                    )
                    else -> throw ProviderFailureException(
                        OpenAiChatWire.classifyApiError(errBody, code)
                    )
                }
            },
            mapTransportError = { e -> throw e }
        )
}
