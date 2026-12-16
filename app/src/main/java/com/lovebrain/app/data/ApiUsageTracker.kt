package com.lovebrain.app.data

import com.lovebrain.app.model.ApiStats
import com.lovebrain.app.model.CostScope
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.StreamUsage
import com.lovebrain.app.util.L
import com.lovebrain.app.util.UsagePricer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 用量与计费的唯一所有者：请求计数、统计快照的持久化、token 用量入账与双条件计费判定。
 */
internal class ApiUsageTracker(private val securePrefs: SecurePrefs) {

    private val _totalRequests = AtomicInteger(0)
    private val _successCount = AtomicInteger(0)
    private val _failCount = AtomicInteger(0)
    private val _totalPromptTokens = AtomicLong(0L)
    private val _totalCompletionTokens = AtomicLong(0L)
    private val _totalCacheHitTokens = AtomicLong(0L)
    private val _totalCacheMissTokens = AtomicLong(0L)

    private val _stats = MutableStateFlow(ApiStats())

    /** 当前统计快照：日志摘要用，口径与内部 _stats.value 逐字一致 */
    val stats: ApiStats get() = _stats.value

    init {
        restoreStats()
    }

    /** 从持久化存储恢复统计数据 */
    fun restoreStats() {
        securePrefs.loadApiStats()?.let { json ->
            runCatching {
                val obj = kotlinx.serialization.json.Json.decodeFromString<
                    kotlinx.serialization.json.JsonObject>(json)
                _totalRequests.set(obj["totalRequests"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0)
                _successCount.set(obj["successCount"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0)
                _failCount.set(obj["failCount"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0)
                _totalPromptTokens.set(obj["totalPromptTokens"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L)
                _totalCompletionTokens.set(obj["totalCompletionTokens"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L)
                _totalCacheHitTokens.set(obj["totalCacheHitTokens"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L)
                _totalCacheMissTokens.set(obj["totalCacheMissTokens"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L)
                refreshStats()
                L.w("API stats restored: ${_stats.value}")
            }.onFailure { L.w("恢复 API 统计失败：${it.javaClass.simpleName}") }
        }
    }

    /** 持久化统计数据 */
    private fun persistStats() {
        val s = _stats.value
        val json = """{"totalRequests":${s.totalRequests},"successCount":${s.successCount},"failCount":${s.failCount},"totalPromptTokens":${s.totalPromptTokens},"totalCompletionTokens":${s.totalCompletionTokens},"totalCacheHitTokens":${s.totalCacheHitTokens},"totalCacheMissTokens":${s.totalCacheMissTokens}}"""
        securePrefs.saveApiStats(json)
    }

    /** 刷新统计快照 */
    private fun refreshStats() {
        _stats.value = ApiStats(
            totalRequests = _totalRequests.get(),
            successCount = _successCount.get(),
            failCount = _failCount.get(),
            totalPromptTokens = _totalPromptTokens.get(),
            totalCompletionTokens = _totalCompletionTokens.get(),
            totalCacheHitTokens = _totalCacheHitTokens.get(),
            totalCacheMissTokens = _totalCacheMissTokens.get()
        )
        persistStats()
    }

    /**
     * 一次请求开始（流式）：请求数 +1 并刷新快照。
     */
    fun startRequest() {
        _totalRequests.incrementAndGet()
        refreshStats()
    }

    /**
     * 一次请求开始（非流式）：只 +1 计数，不在此处刷新快照——
     * 快照由随后的 success/failure 刷新落盘。
     */
    fun countRequest() {
        _totalRequests.incrementAndGet()
    }

    /** 一次请求成功 */
    fun recordSuccess() {
        _successCount.incrementAndGet()
        refreshStats()
    }

    /** 一次请求失败（调用方已确认那不是用户取消） */
    fun recordFailure() {
        _failCount.incrementAndGet()
        refreshStats()
    }

    /** 输出统计摘要到日志（每次生成后调用） */
    fun logStatsSummary() {
        val s = _stats.value
        L.w("=== API Stats Summary ===")
        L.w("  Requests: ${s.totalRequests} (ok=${s.successCount}, fail=${s.failCount}, rate=${(s.successRate * 100).toInt()}%)")
        L.w("  Tokens: prompt=${s.totalPromptTokens}(hit=${s.totalCacheHitTokens},miss=${s.totalCacheMissTokens}) completion=${s.totalCompletionTokens} total=${s.totalTokens}")
        val cacheRate = if (s.totalPromptTokens > 0) (s.totalCacheHitTokens.toFloat() / s.totalPromptTokens * 100).toInt() else 0
        L.w("  Cache hit rate: $cacheRate%")
        L.w("=========================")
    }

    /**
     * 计费必须绑定实际请求 config，禁止读取响应时的 active ticket/model。
     * @param config 请求开始时冻结的 ProviderRequestConfig 快照
     * @param scope  计费来源标识（FOREGROUND=悬浮窗流式 / BACKGROUND=后台非流式），只进日志
     */
    fun logUsage(
        root: JsonObject,
        config: ProviderRequestConfig,
        scope: CostScope
    ): StreamUsage? {
        val rawUsage = root["usage"] ?: return null
        if (rawUsage == JsonNull) return null
        val usage = rawUsage.jsonObject
        val hit = usage.intOrZero("prompt_cache_hit_tokens")
        val miss = usage.intOrZero("prompt_cache_miss_tokens")
        val prompt = usage.intOrZero("prompt_tokens")
        val completion = usage.intOrZero("completion_tokens")
        // 更新统计计数器
        _totalPromptTokens.addAndGet(prompt.toLong())
        _totalCompletionTokens.addAndGet(completion.toLong())
        _totalCacheHitTokens.addAndGet(hit.toLong())
        _totalCacheMissTokens.addAndGet(miss.toLong())
        refreshStats()
        L.w("API usage: prompt=$prompt(hit=$hit,miss=$miss) completion=$completion")
        // 计费双条件使用 config.baseUrl / config.model：响应回来时用户可能已切走工单，不能读 active 的
        val hasCacheFields = usage.containsKey("prompt_cache_hit_tokens") || usage.containsKey("prompt_cache_miss_tokens")
        var costYuan: Double? = null
        if (UsagePricer.shouldBill(config.baseUrl, hasCacheFields)) {
            val tier = UsagePricer.priceTier(config.model)
            val peak = UsagePricer.isPeakHourBeijing(Instant.now())
            val cost = UsagePricer.costYuan(hit.toLong(), miss.toLong(), completion.toLong(), tier, peak)
            if (cost > 0.0) {
                costYuan = cost
                L.w("Cost billed: ${"%.4f".format(cost)} yuan (tier=$tier, peak=$peak, scope=$scope)")
            }
        }
        return StreamUsage(
            promptTokens = prompt.takeIf { it > 0 },
            completionTokens = completion.takeIf { it > 0 },
            costYuan = costYuan
        )
    }

    private fun JsonObject.intOrZero(key: String): Int =
        this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.intOrNull ?: 0
}
