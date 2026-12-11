package com.lovebrain.app.data

import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderRequestConfig
import java.util.concurrent.ConcurrentHashMap

/** Reuse the accepted shape for this ticket and request preference. */
internal class ThinkingShapeCache {
    private data class Key(val ticket: String, val url: String, val model: String, val thinking: Boolean, val stream: Boolean)

    private val shapes = ConcurrentHashMap<Key, OpenAiChatWire.ThinkingAttempt>()

    fun session(config: ProviderRequestConfig, thinking: Boolean, stream: Boolean): Session {
        val key = Key(config.ticketId, config.baseUrl, config.model, thinking, stream)
        val cached = shapes[key]
        return Session(
            thinking,
            cached,
            remember = { shapes[key] = it },
            forget = { if (cached != null) shapes.remove(key, cached) }
        )
    }

    class Session(
        private val thinking: Boolean,
        private val cached: OpenAiChatWire.ThinkingAttempt?,
        private val remember: (OpenAiChatWire.ThinkingAttempt) -> Unit,
        private val forget: () -> Unit
    ) {
        private val initial = OpenAiChatWire.initialThinkingAttempt(thinking)
        private val tried = mutableSetOf<OpenAiChatWire.ThinkingAttempt>()
        var current = cached ?: initial
            private set

        fun accepted() = remember(current)

        fun advance(failure: ProviderFailure): Boolean {
            tried += current
            if (!OpenAiChatWire.isThinkingShapeRejection(current, failure)) return false
            val next = if (current == cached) {
                forget()
                initial.takeUnless { it in tried }
                    ?: OpenAiChatWire.shouldRetryNextShape(thinking, current, failure)
            } else {
                OpenAiChatWire.shouldRetryNextShape(thinking, current, failure)
            }
            val unused = if (next != null && next in tried) {
                OpenAiChatWire.shouldRetryNextShape(thinking, next, failure)
            } else next
            current = unused?.takeUnless { it in tried } ?: return false
            return true
        }
    }
}
