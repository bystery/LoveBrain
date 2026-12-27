package com.lovebrain.app.service

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.lovebrain.app.R
import com.lovebrain.app.domain.CapturePolicy
import com.lovebrain.app.util.L
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** 官方 `MediaProjection` 单次截屏授权回传给 [FloatingService] 的结果。 */
internal sealed interface ScreenCaptureConsentResult {
    /**
     * 用户已授权，且已在透明跳板仍可见时拉起 [MediaProjectionCaptureService] 进入 `mediaProjection` 前台态；
     * [FloatingService] 只需在瞬隐悬浮窗与等待系统框淡出后释放该 `captureToken` 的取帧闸门。
     */
    data class Granted(val captureToken: String) : ScreenCaptureConsentResult

    /** 用户主动取消授权（返回键 / 拒绝），[FloatingService] 应静默恢复面板。 */
    data object Cancelled : ScreenCaptureConsentResult

    /** 拉起系统授权弹窗或提升前台服务失败，[FloatingService] 应恢复面板并提示错误。 */
    data class Failed(val reason: String, val userMessage: String) : ScreenCaptureConsentResult
}

/**
 * 进程内单次 `MediaProjection` 授权回调注册表。
 *
 * 与 [PickerCallbackRegistry] 同构：
 * - 每个 `requestToken` 至多绑定一个回调，经 `AtomicBoolean` 保证恰好回调一次；
 * - 跳板进入 `onCreate` 时触发 [markLaunched] 解除拉起看门狗，发起方另有总授权时限兜底（严格小于 [ENTRY_TTL_MS]）；
 * - 进程被系统回收后残留的透明跳板找不到对应 token 时静默退出，不误触悬浮窗状态。
 *
 * 回调是显式**认领**契约 `(ScreenCaptureConsentResult) -> Boolean`：返回 `true` 表示 [FloatingService] 确实接管了终态；
 * 返回 `false` 表示它已取消/超时/销毁（此时 [FloatingService] 自己已在回调内撤销 `Granted` 携带的 FGS 槽位）。
 * 投递函数把认领结果原样透传给跳板，跳板据此决定是否需要兜底 `cancelCapture`。
 */
internal class ScreenCaptureConsentRegistry(
    private val clockMs: () -> Long = { SystemClock.uptimeMillis() }
) {
    private data class Entry(
        val createdAtMs: Long,
        val onLaunched: (() -> Unit)? = null,
        var launched: Boolean = false,
        val callback: (ScreenCaptureConsentResult) -> Boolean
    )

    private val lock = Any()
    private val pending = HashMap<String, Entry>()

    fun register(
        requestToken: String,
        onLaunched: (() -> Unit)? = null,
        callback: (ScreenCaptureConsentResult) -> Boolean
    ): (ScreenCaptureConsentResult) -> Boolean {
        val token = requestToken.trim()
        require(token.isNotEmpty()) { "requestToken must not be blank" }
        val delivered = AtomicBoolean(false)
        val now = clockMs()
        synchronized(lock) {
            pruneExpiredLocked(now)
            pending[token] = Entry(createdAtMs = now, onLaunched = onLaunched, callback = callback)
        }
        return deliver@{ result: ScreenCaptureConsentResult ->
            if (!delivered.compareAndSet(false, true)) {
                return@deliver false
            }
            val entry = synchronized(lock) {
                pruneExpiredLocked(clockMs())
                pending.remove(token)
            }
            entry?.callback?.invoke(result) ?: false
        }
    }

    fun markLaunched(requestToken: String?): Boolean {
        val token = requestToken?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val onLaunched = synchronized(lock) {
            pruneExpiredLocked(clockMs())
            val entry = pending[token] ?: return false
            if (entry.launched) return false
            entry.launched = true
            entry.onLaunched
        }
        onLaunched?.invoke()
        return true
    }

    fun cancel(requestToken: String): Boolean {
        val token = requestToken.trim()
        if (token.isEmpty()) return false
        val entry = synchronized(lock) { pending.remove(token) } ?: return false
        // 发起方自己撤销：它必然知道自己已取消，回调返回的认领结果无需理会
        entry.callback(ScreenCaptureConsentResult.Cancelled)
        return true
    }

    /** 投递终态并返回接收方是否认领；槽位不存在（已取消 / 过期 / 已投递过）同样返回 `false`。 */
    fun deliver(requestToken: String?, result: ScreenCaptureConsentResult): Boolean {
        val token = requestToken?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val entry = synchronized(lock) {
            pruneExpiredLocked(clockMs())
            pending.remove(token)
        } ?: return false
        return entry.callback(result)
    }

    fun hasPending(requestToken: String?): Boolean {
        val token = requestToken?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val now = clockMs()
        return synchronized(lock) {
            pruneExpiredLocked(now)
            pending.containsKey(token)
        }
    }

    internal fun pendingCount(): Int {
        val now = clockMs()
        return synchronized(lock) {
            pruneExpiredLocked(now)
            pending.size
        }
    }

    private fun pruneExpiredLocked(nowMs: Long) {
        val expiredKeys = pending.entries
            .filter { (_, entry) ->
                entry.createdAtMs > 0L && nowMs - entry.createdAtMs > ENTRY_TTL_MS
            }
            .map { it.key }
        expiredKeys.forEach { pending.remove(it) }
    }

    companion object {
        /** 远大于 FloatingService 的授权总等待时限（5 分钟），避免授权框停留期间先行过期丢弃回调 */
        internal const val ENTRY_TTL_MS = 10L * 60_000L
    }
}

/**
 * 悬浮窗 Service 未开启无障碍快速截屏时，拉起 Android 官方 `MediaProjection` 单次授权弹窗的透明跳板 Activity。
 *
 * - Manifest 声明 `exported="false"`、`taskAffinity=""`、`excludeFromRecents="true"` 与透明主题，
 *   配合 `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_MULTIPLE_TASK` 独立微任务，不顶掉宿主聊天应用；
 * - Android 14+ (API 34+) 使用 `MediaProjectionConfig.createConfigForDefaultDisplay()` 默认整屏授权，减少选择步骤；
 * - 收到 `RESULT_OK` 后在**当前跳板仍可见**时立即启动 [MediaProjectionCaptureService] 进入前台态，
 *   满足 Android 15 对 `FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION` 启动时机的要求（不依赖 `finish()` 后的宽限期）；
 * - 无论同意、取消、过期、配置重建还是异常销毁，都经同一个 `AtomicBoolean` 恰好投递一次终态并静默 `finish()`。
 */
class ScreenCaptureConsentActivity : ComponentActivity() {

    private val delivered = AtomicBoolean(false)
    private var requestToken: String? = null

    private val consentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { activityResult ->
        val data = activityResult.data
        if (activityResult.resultCode == Activity.RESULT_OK && data != null) {
            startForegroundCaptureAndDeliver(activityResult.resultCode, data)
        } else {
            deliverOnce(ScreenCaptureConsentResult.Cancelled)
        }
        finishSilently()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyNoTransitionOverride(overrideType = Activity.OVERRIDE_TRANSITION_OPEN)

        val token = intent?.getStringExtra(EXTRA_REQUEST_TOKEN)?.trim()?.takeIf { it.isNotEmpty() }
        if (token == null) {
            L.w("screen capture consent trampoline launched without token, finishing")
            delivered.set(true)
            finishSilently()
            return
        }
        requestToken = token

        if (savedInstanceState != null) {
            L.w("screen capture consent trampoline recreated, cancelling pending token")
            deliverOnce(ScreenCaptureConsentResult.Cancelled)
            finishSilently()
            return
        }

        if (!consentRegistry.hasPending(token)) {
            L.w("screen capture consent trampoline launched without pending token, finishing")
            delivered.set(true)
            finishSilently()
            return
        }

        consentRegistry.markLaunched(token)
        launchSystemConsentPrompt()
    }

    private fun startForegroundCaptureAndDeliver(resultCode: Int, resultData: Intent) {
        val token = requestToken
        if (token == null || !consentRegistry.hasPending(token)) {
            // 槽位在授权期间已被发起方撤销：FGS 尚未拉起，无需撤销
            deliverOnce(ScreenCaptureConsentResult.Cancelled)
            return
        }
        val captureToken = UUID.randomUUID().toString()
        MediaProjectionCaptureService.resultRegistry.prepareSlot(captureToken)
        try {
            val serviceIntent = MediaProjectionCaptureService.buildStartIntent(
                context = this,
                requestToken = captureToken,
                resultCode = resultCode,
                resultData = resultData
            )
            ContextCompat.startForegroundService(this, serviceIntent)
            // 交接失败有两种：consent 槽位已被取消/移除/过期，或 FloatingService 回调明确表示未认领。
            // 两种情况下 FGS 都已被拉起而无人会来释放闸门，必须当场撤销，不等闸门 5 秒超时
            if (!deliverOnce(ScreenCaptureConsentResult.Granted(captureToken))) {
                MediaProjectionCaptureService.cancelCapture(captureToken)
            }
        } catch (e: Exception) {
            L.e("media projection service start failed (${e.javaClass.simpleName})")
            MediaProjectionCaptureService.cancelCapture(captureToken)
            deliverOnce(
                ScreenCaptureConsentResult.Failed(
                    reason = CapturePolicy.REASON_CAPTURE_FAILED,
                    userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
                )
            )
        }
    }

    private fun launchSystemConsentPrompt() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (manager == null) {
            L.w("MediaProjectionManager unavailable")
            deliverOnce(
                ScreenCaptureConsentResult.Failed(
                    reason = CapturePolicy.REASON_CAPTURE_FAILED,
                    userMessage = getString(R.string.screen_capture_consent_unsupported)
                )
            )
            finishSilently()
            return
        }
        val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        try {
            consentLauncher.launch(captureIntent)
        } catch (e: ActivityNotFoundException) {
            L.e("screen capture consent activity not found (${e.javaClass.simpleName})")
            deliverOnce(
                ScreenCaptureConsentResult.Failed(
                    reason = CapturePolicy.REASON_CAPTURE_FAILED,
                    userMessage = getString(R.string.screen_capture_consent_unavailable)
                )
            )
            finishSilently()
        } catch (e: SecurityException) {
            L.e("screen capture consent launch denied (${e.javaClass.simpleName})")
            deliverOnce(
                ScreenCaptureConsentResult.Failed(
                    reason = CapturePolicy.REASON_CAPTURE_FAILED,
                    userMessage = getString(R.string.screen_capture_consent_denied)
                )
            )
            finishSilently()
        }
    }

    override fun onDestroy() {
        if (!isChangingConfigurations && !delivered.get()) {
            deliverOnce(ScreenCaptureConsentResult.Cancelled)
        }
        super.onDestroy()
    }

    private fun deliverOnce(result: ScreenCaptureConsentResult): Boolean {
        if (!delivered.compareAndSet(false, true)) return false
        val token = requestToken ?: return false
        return consentRegistry.deliver(token, result)
    }

    @Suppress("DEPRECATION")
    private fun finishSilently() {
        finish()
        applyNoTransitionOverride(overrideType = Activity.OVERRIDE_TRANSITION_CLOSE)
    }

    @Suppress("DEPRECATION")
    private fun applyNoTransitionOverride(overrideType: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(overrideType, 0, 0)
        } else {
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        internal const val EXTRA_REQUEST_TOKEN = "extra_screen_capture_consent_token"
        private const val LAUNCH_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK

        internal val consentRegistry = ScreenCaptureConsentRegistry()

        internal fun buildLaunchIntent(context: Context, requestToken: String): Intent =
            Intent(context, ScreenCaptureConsentActivity::class.java).apply {
                putExtra(EXTRA_REQUEST_TOKEN, requestToken)
                addFlags(LAUNCH_FLAGS)
            }
    }
}
