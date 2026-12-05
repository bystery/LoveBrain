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
import com.lovebrain.app.model.PersistentIntention
import com.lovebrain.app.model.ProviderTicket
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.util.L
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer

/**
 * 加密存储：API Key 与全部用户偏好唯一落盘边界（实现 [SettingsStorePort]）。
 * Keystore 不可用时降级至内存 Map 保存 API Key，绝不明文落盘。
 */
class SecurePrefs(context: Context) : SettingsStorePort {

    private val isEncrypted: Boolean
    private val prefs: SharedPreferences
    private var memoryKey: String = ""
    private var memoryTicketKeyMap: MutableMap<String, String>? = null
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
            context.getSharedPreferences("lovebrain_prefs_fallback", Context.MODE_PRIVATE)
        }
        isEncrypted = enc

        if (!isEncrypted) {
            memoryTicketKeyMap = mutableMapOf()
        }
        if (isEncrypted) {
            migrateAndDeleteOldPlaintextKeys(context)
        }

        prefs.edit()
            .remove("saved_messages")
            .remove("saved_user_hint")
            .apply()

        reconcileLegacyCaptureEnabledOnce(context)
    }

    // ═══════════ 兼容旧单 Key 字段（供历史迁移与单测保留） ═══════════

    var apiKey: String
        get() = if (isEncrypted) prefs.getString(KEY_API_KEY, "") ?: "" else memoryKey
        set(value) {
            if (isEncrypted) prefs.edit().putString(KEY_API_KEY, value).apply()
            else memoryKey = value
        }

    var model: String
        get() = prefs.getString(KEY_MODEL, AppConfig.DEFAULT_MODEL) ?: AppConfig.DEFAULT_MODEL
        set(value) = prefs.edit().putString(KEY_MODEL, value).apply()

    var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, AppConfig.API_BASE_URL) ?: AppConfig.API_BASE_URL
        set(value) = prefs.edit().putString(KEY_BASE_URL, value).apply()

    // ═══════════ v1.5 主题与人物上下文 ═══════════

    override var themeId: ThemeId
        get() = ThemeId.fromWire(prefs.getString(KEY_THEME_ID, null))
        set(value) = prefs.edit().putString(KEY_THEME_ID, value.wireValue).apply()

    override var selectedPersonId: String?
        get() = prefs.getString(KEY_SELECTED_PERSON_ID, null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit().putString(KEY_SELECTED_PERSON_ID, value).apply()

    override var thinkingMode: Int
        get() = prefs.getInt(KEY_THINKING, 0).coerceIn(0, 1)
        set(value) = prefs.edit().putInt(KEY_THINKING, value.coerceIn(0, 1)).apply()

    override var activeTicketId: String?
        get() = prefs.getString(KEY_ACTIVE_TICKET_ID, null)
        set(value) = prefs.edit().putString(KEY_ACTIVE_TICKET_ID, value).apply()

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
                .getOrDefault(PersistentIntention())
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

    override var captureAllowedPackages: Set<String>
        get() = prefs.getStringSet(KEY_CAPTURE_ALLOWED_PACKAGES, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_CAPTURE_ALLOWED_PACKAGES, value.toSet()).apply()

    override var connectionVerified: Boolean
        get() = prefs.getBoolean(KEY_CONNECTION_VERIFIED, false)
        set(value) = prefs.edit().putBoolean(KEY_CONNECTION_VERIFIED, value).apply()

    override var connectionVerifiedIdentity: String
        get() = prefs.getString(KEY_CONNECTION_VERIFIED_IDENTITY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CONNECTION_VERIFIED_IDENTITY, value).apply()

    override var inspirationCurrentId: String?
        get() = prefs.getString(KEY_INSPIRATION_CURRENT_ID, null)
        set(value) = prefs.edit().putString(KEY_INSPIRATION_CURRENT_ID, value).apply()

    override var inspirationSavedIds: Set<String>
        get() = prefs.getStringSet(KEY_INSPIRATION_SAVED_IDS, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_INSPIRATION_SAVED_IDS, value.toSet()).apply()

    override var v15MigrationCompleted: Boolean
        get() = prefs.getBoolean(KEY_V15_MIGRATION_COMPLETED, false)
        set(value) = prefs.edit().putBoolean(KEY_V15_MIGRATION_COMPLETED, value).apply()

    override fun saveApiStats(json: String) {
        prefs.edit().putString(KEY_API_STATS, json).apply()
    }

    override fun loadApiStats(): String? = prefs.getString(KEY_API_STATS, null)

    override fun onAnyPreferenceChanged(listener: () -> Unit): () -> Unit {
        val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> listener() }
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        return { runCatching { prefs.unregisterOnSharedPreferenceChangeListener(prefListener) } }
    }

    // ═══════════ 供应商工单与加密分条 API Key ═══════════

    fun getWorkerTicketsJson(): String? = prefs.getString(KEY_TICKER_LIST_JSON, null)
    fun saveWorkerTicketsJson(json: String) {
        prefs.edit().putString(KEY_TICKER_LIST_JSON, json).apply()
    }

    override fun getWorkerTickets(): List<ProviderTicket> {
        val raw = getWorkerTicketsJson() ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<ProviderTicket>>(raw).map { t ->
                when {
                    t.models.isEmpty() && t.model.isNotBlank() -> t.copy(models = listOf(t.model))
                    t.model.isBlank() && t.models.isEmpty() -> {
                        val legacy = prefs.getString("selected_model_${t.id}", null).orEmpty()
                        if (legacy.isNotBlank()) t.copy(model = legacy, models = listOf(legacy)) else t
                    }
                    t.model !in t.models && t.models.isNotEmpty() -> t.copy(model = t.models.first())
                    else -> t
                }
            }
        }.getOrElse { e ->
            L.w("解析工单列表失败：${e.javaClass.simpleName}")
            emptyList()
        }
    }

    override fun setWorkerTickets(tickets: List<ProviderTicket>) {
        val encoded = Json.encodeToString(serializer<List<ProviderTicket>>(), tickets)
        saveWorkerTicketsJson(encoded)
    }

    override fun getWorkerApiKey(ticketId: String): String? {
        if (!isEncrypted) {
            return memoryTicketKeyMap?.get(ticketId)?.takeIf { it.isNotEmpty() }
        }
        return prefs.getString("provider_key_$ticketId", null)
    }

    override fun saveWorkerApiKey(ticketId: String, apiKey: String) {
        if (isEncrypted) {
            prefs.edit().putString("provider_key_$ticketId", apiKey).apply()
        } else {
            memoryTicketKeyMap?.set(ticketId, apiKey)
        }
    }

    override fun deleteWorkerApiKey(ticketId: String) {
        if (isEncrypted) {
            prefs.edit().remove("provider_key_$ticketId").apply()
        }
        memoryTicketKeyMap?.remove(ticketId)
    }

    private fun reconcileLegacyCaptureEnabledOnce(context: Context) {
        if (prefs.contains(KEY_CAPTURE_ENABLED)) return
        val legacyWasActuallyCapturing = runCatching {
            isCaptureServiceEnabledForReconciliation(context) &&
                accessibilityDisclosureVersion >= CURRENT_ACCESSIBILITY_DISCLOSURE_VERSION &&
                captureAllowedPackages.isNotEmpty()
        }.getOrDefault(false)
        prefs.edit().putBoolean(KEY_CAPTURE_ENABLED, legacyWasActuallyCapturing).apply()
        L.w("capture_enabled fail-closed reconciliation wrote=$legacyWasActuallyCapturing")
    }

    private fun isCaptureServiceEnabledForReconciliation(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val self = "${context.packageName}/${AppConfig.CAPTURE_SERVICE_COMPONENT}"
        return enabled.split(':').any { it.trim() == self }
    }

    private fun migrateAndDeleteOldPlaintextKeys(context: Context) {
        val fallbackPrefs = context.getSharedPreferences("lovebrain_prefs_fallback", Context.MODE_PRIVATE)
        val keysToDelete = mutableListOf<String>()
        for ((key, value) in fallbackPrefs.all) {
            if (key.startsWith("provider_key_") && value is String && value.isNotEmpty()) {
                prefs.edit().putString(key, value).apply()
                keysToDelete.add(key)
            }
        }
        if (keysToDelete.isNotEmpty()) {
            val editor = fallbackPrefs.edit()
            keysToDelete.forEach { editor.remove(it) }
            editor.apply()
            L.w("migrated and deleted ${keysToDelete.size} old plaintext keys")
        }
    }

    companion object {
        const val CURRENT_ACCESSIBILITY_DISCLOSURE_VERSION = 1

        private const val KEY_API_KEY = "deepseek_api_key"
        private const val KEY_MODEL = "deepseek_model"
        private const val KEY_BASE_URL = "api_base_url"
        private const val KEY_THEME_ID = "v15_theme_id"
        private const val KEY_SELECTED_PERSON_ID = "v15_selected_person_id"
        private const val KEY_THINKING = "thinking_enabled"
        private const val KEY_API_STATS = "saved_api_stats"
        private const val KEY_PANEL_WIDTH = "panel_width"
        private const val KEY_PANEL_HEIGHT = "panel_height"
        private const val KEY_AUTO_COLLAPSE_OUTSIDE = "panel_auto_collapse_outside"
        private const val KEY_PERSISTENT_INTENTION = "v15_persistent_intention"
        private const val KEY_CAPTURE_ENABLED = "capture_enabled"
        private const val KEY_ACCESSIBILITY_DISCLOSURE_VERSION = "accessibility_disclosure_version"
        private const val KEY_CAPTURE_ALLOWED_PACKAGES = "capture_allowed_packages"
        private const val KEY_CONNECTION_VERIFIED = "connection_verified"
        private const val KEY_CONNECTION_VERIFIED_IDENTITY = "connection_verified_identity"
        private const val KEY_INSPIRATION_CURRENT_ID = "v15_inspiration_current_id"
        private const val KEY_INSPIRATION_SAVED_IDS = "v15_inspiration_saved_ids"
        private const val KEY_V15_MIGRATION_COMPLETED = "v15_legacy_migration_done"
        private const val KEY_TICKER_LIST_JSON = "worker_tickets_json"
        private const val KEY_ACTIVE_TICKET_ID = "active_ticket_id"
    }
}
