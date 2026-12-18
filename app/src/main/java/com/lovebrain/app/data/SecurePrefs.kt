package com.lovebrain.app.data

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.lovebrain.app.AppConfig
import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.model.ChatStyle
import com.lovebrain.app.model.PersistentIntention
import com.lovebrain.app.model.ProviderTicket
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.util.L
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * 加密存储：API Key 与全部用户偏好唯一落盘边界（实现 [SettingsStorePort]）。
 * Keystore 不可用时降级至内存 Map 保存 API Key，绝不明文落盘。
 */
class SecurePrefs(context: Context) : SettingsStorePort {

    private val isEncrypted: Boolean
    override val isEncryptedStorageReady: Boolean get() = isEncrypted
    private val prefs: SharedPreferences
    private val memoryTicketKeyMap = ConcurrentHashMap<String, String>()
    private val json = Json { ignoreUnknownKeys = true }

    init {
        var enc = true
        prefs = runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "lovebrain_secure_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse {
            enc = false
            runCatching { L.e("SecurePrefs Keystore unavailable, using volatile in-memory key store", it) }
            context.getSharedPreferences("lovebrain_prefs_fallback", Context.MODE_PRIVATE)
        }
        isEncrypted = enc

        if (isEncrypted) {
            migrateAndDeleteOldPlaintextKeys(context)
        }

        prefs.edit()
            .remove("saved_messages")
            .remove("saved_user_hint")
            .remove(LEGACY_KEY_CAPTURE_ALLOWED_PACKAGES)
            .apply()

        reconcileLegacyCaptureEnabledOnce(context)
    }

    // ═══════════ 主题与人物上下文 ═══════════

    override var themeId: ThemeId
        get() = ThemeId.fromWire(prefs.getString(KEY_THEME_ID, null))
        set(value) = prefs.edit().putString(KEY_THEME_ID, value.wireValue).apply()

    override var selectedPersonId: String?
        get() = prefs.getString(KEY_SELECTED_PERSON_ID, null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit().putString(KEY_SELECTED_PERSON_ID, value).apply()

    override var activeTicketId: String?
        get() = prefs.getString(KEY_ACTIVE_TICKET_ID, null)
        set(value) = prefs.edit().putString(KEY_ACTIVE_TICKET_ID, value).apply()

    override var chatStyle: ChatStyle
        get() = ChatStyle.fromWire(prefs.getString(KEY_CHAT_STYLE, null))
        set(value) = prefs.edit().putString(KEY_CHAT_STYLE, value.wireValue).apply()

    // ═══════════ 悬浮窗几何与交互偏好 ═══════════

    override var panelWidth: Int
        get() = prefs.getInt(KEY_PANEL_WIDTH, 0)
        set(value) = prefs.edit().putInt(KEY_PANEL_WIDTH, value).apply()

    override var panelHeight: Int
        get() = prefs.getInt(KEY_PANEL_HEIGHT, 0)
        set(value) = prefs.edit().putInt(KEY_PANEL_HEIGHT, value).apply()

    override var panelBackdropOpacityPercent: Int
        get() = PanelBackdropOpacity.snapPercent(
            prefs.getInt(PanelBackdropOpacity.PREF_KEY, PanelBackdropOpacity.DEFAULT_PERCENT)
        )
        set(value) = prefs.edit()
            .putInt(PanelBackdropOpacity.PREF_KEY, PanelBackdropOpacity.snapPercent(value)).apply()

    override var autoCollapseOutside: Boolean
        get() = prefs.getBoolean(KEY_AUTO_COLLAPSE_OUTSIDE, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_COLLAPSE_OUTSIDE, value).apply()

    override var bubbleSizeDp: Int
        get() = BubbleSizeTier.snapDp(
            prefs.getInt(BubbleSizeTier.PREF_KEY, BubbleSizeTier.DEFAULT_DP)
        )
        set(value) = prefs.edit()
            .putInt(BubbleSizeTier.PREF_KEY, BubbleSizeTier.snapDp(value)).apply()

    override var replyCardLayout: ReplyCardLayout
        get() = ReplyCardLayout.from(prefs.getString(ReplyCardLayout.PREF_KEY, null))
        set(value) = prefs.edit().putString(ReplyCardLayout.PREF_KEY, value.name).apply()

    override var persistentIntention: PersistentIntention
        get() {
            val raw = prefs.getString(KEY_PERSISTENT_INTENTION, null) ?: return PersistentIntention()
            return runCatching { json.decodeFromString<PersistentIntention>(raw) }
                .getOrElse { e ->
                    L.w("解析持续意图失败：${e.javaClass.simpleName}")
                    PersistentIntention()
                }
        }
        set(value) {
            prefs.edit().putString(KEY_PERSISTENT_INTENTION, json.encodeToString(value)).apply()
        }

    // ═══════════ 无障碍捕获（默认 fail-closed） ═══════════

    override var captureEnabled: Boolean
        get() = prefs.getBoolean(KEY_CAPTURE_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_CAPTURE_ENABLED, value).apply()

    override var accessibilityDisclosureVersion: Int
        get() = prefs.getInt(KEY_ACCESSIBILITY_DISCLOSURE_VERSION, 0)
        set(value) = prefs.edit().putInt(KEY_ACCESSIBILITY_DISCLOSURE_VERSION, value).apply()

    override var inspirationCurrentId: String?
        get() = prefs.getString(KEY_INSPIRATION_CURRENT_ID, null)
        set(value) = prefs.edit().putString(KEY_INSPIRATION_CURRENT_ID, value).apply()

    override var inspirationSavedIds: Set<String>
        get() = prefs.getStringSet(KEY_INSPIRATION_SAVED_IDS, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_INSPIRATION_SAVED_IDS, value.toSet()).apply()

    override var v15MigrationCompleted: Boolean
        get() = prefs.getBoolean(KEY_V15_MIGRATION_COMPLETED, false)
        set(value) = prefs.edit().putBoolean(KEY_V15_MIGRATION_COMPLETED, value).apply()

    override var v15MigrationV2Completed: Boolean
        get() = prefs.getBoolean(KEY_V15_MIGRATION_V2_COMPLETED, false)
        set(value) = prefs.edit().putBoolean(KEY_V15_MIGRATION_V2_COMPLETED, value).apply()

    override fun saveApiStats(json: String) {
        prefs.edit().putString(KEY_API_STATS, json).apply()
    }

    override fun loadApiStats(): String? = prefs.getString(KEY_API_STATS, null)

    // ═══════════ 供应商工单与加密分条 API Key ═══════════

    fun getWorkerTicketsJson(): String? = prefs.getString(KEY_TICKER_LIST_JSON, null)
    fun saveWorkerTicketsJson(json: String) {
        prefs.edit().putString(KEY_TICKER_LIST_JSON, json).apply()
    }

    override fun getWorkerTickets(): List<ProviderTicket> = getWorkerTicketsOrNull() ?: emptyList()

    override fun getWorkerTicketsOrNull(): List<ProviderTicket>? {
        val raw = try {
            getWorkerTicketsJson()
        } catch (e: ClassCastException) {
            runCatching { L.e("读取工单列表类型异常，已拒绝按空列表覆盖", e) }
            return null
        }
        return WorkerTicketsCodec.decodeTicketsOrNull(
            raw = raw,
            legacyModelLookup = { legacyId -> prefs.getString("selected_model_$legacyId", null) },
            onCorrupted = { e -> runCatching { L.e("解析工单列表失败，已拒绝按空列表覆盖", e) } }
        )
    }

    override fun setWorkerTickets(tickets: List<ProviderTicket>) {
        val encoded = Json.encodeToString(serializer<List<ProviderTicket>>(), tickets)
        saveWorkerTicketsJson(encoded)
    }

    override fun getWorkerApiKey(ticketId: String): String? {
        if (!isEncrypted) {
            return memoryTicketKeyMap[ticketId]?.takeIf { it.isNotEmpty() }
        }
        return prefs.getString("provider_key_$ticketId", null)
    }

    override fun saveWorkerApiKey(ticketId: String, apiKey: String) {
        if (isEncrypted) {
            prefs.edit().putString("provider_key_$ticketId", apiKey).apply()
        } else {
            memoryTicketKeyMap[ticketId] = apiKey
        }
    }

    override fun deleteWorkerApiKey(ticketId: String) {
        if (isEncrypted) {
            prefs.edit().remove("provider_key_$ticketId").apply()
        }
        memoryTicketKeyMap.remove(ticketId)
    }

    private fun reconcileLegacyCaptureEnabledOnce(context: Context) {
        if (prefs.contains(KEY_CAPTURE_ENABLED)) return
        val legacyWasActuallyCapturing = runCatching {
            isCaptureServiceEnabledForReconciliation(context) &&
                accessibilityDisclosureVersion >= CURRENT_ACCESSIBILITY_DISCLOSURE_VERSION
        }.getOrDefault(false)
        prefs.edit().putBoolean(KEY_CAPTURE_ENABLED, legacyWasActuallyCapturing).apply()
        L.w("capture_enabled fail-closed reconciliation wrote=$legacyWasActuallyCapturing")
    }

    private fun isCaptureServiceEnabledForReconciliation(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val component = AppConfig.CAPTURE_SERVICE_COMPONENT
        val fullSelf = "${context.packageName}/$component"
        val shortSelf = if (component.startsWith("${context.packageName}.")) {
            "${context.packageName}/${component.removePrefix(context.packageName)}"
        } else {
            fullSelf
        }
        return enabled.split(':').any { entry ->
            val trimmed = entry.trim()
            trimmed == fullSelf || trimmed == shortSelf
        }
    }

    private fun migrateAndDeleteOldPlaintextKeys(context: Context) {
        val fallbackPrefs = context.getSharedPreferences("lovebrain_prefs_fallback", Context.MODE_PRIVATE)
        migrateFallbackToEncrypted(
            fallbackEntries = fallbackPrefs.all,
            mainHasTickets = !getWorkerTicketsJson().isNullOrBlank(),
            mainHasActiveTicket = !activeTicketId.isNullOrBlank(),
            copyToEncrypted = { key, value ->
                when (value) {
                    is String -> prefs.edit().putString(key, value).apply()
                    is Boolean -> prefs.edit().putBoolean(key, value).apply()
                    is Int -> prefs.edit().putInt(key, value).apply()
                    is Long -> prefs.edit().putLong(key, value).apply()
                    is Float -> prefs.edit().putFloat(key, value).apply()
                }
            },
            removeFromFallback = { keys ->
                val editor = fallbackPrefs.edit()
                keys.forEach { editor.remove(it) }
                editor.apply()
                L.w("migrated and deleted ${keys.size} fallback preference entries")
            }
        )
    }

    companion object {
        const val CURRENT_ACCESSIBILITY_DISCLOSURE_VERSION = AppConfig.CAPTURE_DISCLOSURE_VERSION

        private const val KEY_THEME_ID = "v15_theme_id"
        private const val KEY_SELECTED_PERSON_ID = "v15_selected_person_id"
        private const val KEY_API_STATS = "saved_api_stats"
        private const val KEY_PANEL_WIDTH = "panel_width"
        private const val KEY_PANEL_HEIGHT = "panel_height"
        private const val KEY_AUTO_COLLAPSE_OUTSIDE = "panel_auto_collapse_outside"
        private const val KEY_PERSISTENT_INTENTION = "v15_persistent_intention"
        private const val KEY_CAPTURE_ENABLED = "capture_enabled"
        private const val KEY_ACCESSIBILITY_DISCLOSURE_VERSION = "accessibility_disclosure_version"
        private const val LEGACY_KEY_CAPTURE_ALLOWED_PACKAGES = "capture_allowed_packages"
        private const val KEY_INSPIRATION_CURRENT_ID = "v15_inspiration_current_id"
        private const val KEY_INSPIRATION_SAVED_IDS = "v15_inspiration_saved_ids"
        private const val KEY_V15_MIGRATION_COMPLETED = "v15_legacy_migration_done"
        private const val KEY_V15_MIGRATION_V2_COMPLETED = "v15_legacy_migration_v2_done"
        private const val KEY_TICKER_LIST_JSON = "worker_tickets_json"
        private const val KEY_ACTIVE_TICKET_ID = "active_ticket_id"
        private const val KEY_CHAT_STYLE = "v15_chat_style"
    }
}

/** 工单列表持久化 JSON 损坏异常：区分「未配置（空）」与「存储损坏」，阻止写路径覆盖清空。 */
internal class CorruptedListException(
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

/** 工单列表 JSON 解码与旧模型字段迁移（纯 JVM 可测）。 */
internal object WorkerTicketsCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun decodeTicketsOrThrow(
        raw: String?,
        legacyModelLookup: (String) -> String? = { null }
    ): List<ProviderTicket> {
        if (raw.isNullOrBlank()) return emptyList()
        val decoded = try {
            json.decodeFromString<List<ProviderTicket>>(raw)
        } catch (e: Exception) {
            throw CorruptedListException("本地供应商配置数据损坏，无法解析", e)
        }
        return decoded.map { t ->
            when {
                t.models.isEmpty() && t.model.isNotBlank() -> t.copy(models = listOf(t.model))
                t.model.isBlank() && t.models.isEmpty() -> {
                    val legacy = legacyModelLookup(t.id).orEmpty()
                    if (legacy.isNotBlank()) t.copy(model = legacy, models = listOf(legacy)) else t
                }
                t.model !in t.models && t.models.isNotEmpty() -> t.copy(model = t.models.first())
                else -> t
            }
        }
    }

    fun decodeTicketsOrNull(
        raw: String?,
        legacyModelLookup: (String) -> String? = { null },
        onCorrupted: (CorruptedListException) -> Unit = {}
    ): List<ProviderTicket>? = try {
        decodeTicketsOrThrow(raw, legacyModelLookup)
    } catch (e: CorruptedListException) {
        onCorrupted(e)
        null
    }
}

/**
 * 从 `lovebrain_prefs_fallback` 恢复 Keystore 临时降级期间写入的密钥与供应商工单，
 * 防止重启回到加密存储后丢失新建供应商（纯 JVM 可测）。
 */
internal fun migrateFallbackToEncrypted(
    fallbackEntries: Map<String, *>,
    mainHasTickets: Boolean,
    mainHasActiveTicket: Boolean,
    copyToEncrypted: (String, Any) -> Unit,
    removeFromFallback: (Collection<String>) -> Unit
) {
    val keysToDelete = mutableListOf<String>()
    for ((key, value) in fallbackEntries) {
        if (value == null) continue
        when {
            key.startsWith("provider_key_") && value is String && value.isNotEmpty() -> {
                copyToEncrypted(key, value)
                keysToDelete.add(key)
            }
            key == "worker_tickets_json" && value is String && !mainHasTickets -> {
                copyToEncrypted(key, value)
                keysToDelete.add(key)
            }
            key == "active_ticket_id" && value is String && !mainHasActiveTicket -> {
                copyToEncrypted(key, value)
                keysToDelete.add(key)
            }
        }
    }
    if (keysToDelete.isNotEmpty()) {
        removeFromFallback(keysToDelete)
    }
}
