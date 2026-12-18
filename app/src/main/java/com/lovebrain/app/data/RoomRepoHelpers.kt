package com.lovebrain.app.data

import com.lovebrain.app.data.db.UsageEventEntity
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

internal val roomStorageJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

private val CJK_CHAR_REGEX = Regex("""[\u4E00-\u9FFF]""")

internal suspend fun safeRoomCommit(
    fallbackError: String = "保存失败，请重试",
    op: String = "room",
    block: suspend () -> Unit
): CommitResult = try {
    block()
    CommitResult.Success
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    val businessMessage = e.message
        ?.takeIf { e is IllegalArgumentException || e is IllegalStateException }
        ?.trim()
        ?.takeIf { msg ->
            msg.isNotEmpty() &&
                !msg.contains('\n') &&
                !msg.contains('\r') &&
                CJK_CHAR_REGEX.containsMatchIn(msg)
        }
    if (businessMessage != null) {
        CommitResult.Failure(businessMessage)
    } else {
        L.w("room commit failed op=$op cause=${e.javaClass.simpleName}")
        CommitResult.Failure(fallbackError)
    }
}

internal inline fun <reified T> decodeRoomJsonOrNull(field: String, raw: String?): T? {
    if (raw == null) return null
    return try {
        roomStorageJson.decodeFromString<T>(raw)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        L.w("decode DB JSON failed field=$field cause=${e.javaClass.simpleName} rawLen=${raw.length}")
        null
    }
}

internal inline fun <reified T> decodeRoomJsonOrDefault(field: String, raw: String, default: T): T =
    decodeRoomJsonOrNull<T>(field, raw) ?: default

internal inline fun <reified E : Enum<E>> decodeRoomEnumOrNull(field: String, raw: String): E? = try {
    enumValueOf<E>(raw)
} catch (e: IllegalArgumentException) {
    L.w("decode DB enum failed field=$field cause=${e.javaClass.simpleName}")
    null
}

internal inline fun <reified E : Enum<E>> decodeRoomEnumOrDefault(field: String, raw: String, default: E): E =
    decodeRoomEnumOrNull<E>(field, raw) ?: default

internal fun UsageEntry.toRoomEntity(defaultPersonLabel: String): UsageEventEntity = UsageEventEntity(
    id = id,
    personId = personId?.value,
    personDisplayLabel = personDisplayLabel.ifBlank { defaultPersonLabel },
    providerId = providerId?.value,
    providerName = providerName,
    modelName = modelName,
    kind = kind.name,
    source = source.name,
    epochMillis = epochMillis,
    amountMicros = amountMicros,
    currency = currency,
    firstTokenMillis = firstTokenMillis
)
