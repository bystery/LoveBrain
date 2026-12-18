package com.lovebrain.app.util

/**
 * 单条回复流式增量更新事件，供 UI 边收边显。
 *
 * 稳定索引约定（与 PromptComposer 终态校验保持一致）：
 * - 顶层 `recommended`：固定 `index = 0`，`key = "recommended"`，`tag = "推荐"`；
 * - 顶层 `ideas` 数组元素：按原始 0-based 下标 + 1 分配 `index = rawArrayIndex + 1`，`key = "idea_$index"`；
 *   空白项或非对象项跳过不发卡，不改变后续元素的原始下标。
 */
internal data class StreamedReplyPartial(
    val index: Int,
    val key: String,
    val tag: String,
    val text: String
)

/**
 * 单条回复流式闭合完成事件（每条稳定 [index]/[key] 至多发射一次）。
 *
 * 稳定索引与 [key] 规则同 [StreamedReplyPartial]：`recommended` 固定为 `0`/`"recommended"`，
 * `ideas` 元素固定为 `rawArrayIndex + 1`/`"idea_$index"`；[tag] 与 [text] 均已 `trim()`。
 */
internal data class StreamedReplyCard(
    val index: Int,
    val key: String,
    val tag: String,
    val text: String
)

/**
 * 字符级增量 JSON 流式解析器，面向 `{"recommended": "...", "ideas": [{"text": "...", "tag": "..."}]}` 协议。
 *
 * 解析行为：
 * - 自动跳过首个顶层 `{` 之前的所有非 JSON 前导文本与 Markdown 代码围栏（如 ```` ```json ````）；顶层 `}` 闭合后停止消费；
 * - 读到顶层 `"recommended"` 字符串时逐字触发 `onPartial(index=0, key="recommended", tag="推荐", ...)`，
 *   闭合引号立即触发 `onCandidate(index=0, key="recommended", tag="推荐", trimmed)`（空白不发）；
 * - 进入顶层 `"ideas": [` 后，按原始 0-based 数组下标 + 1（`index = rawArrayIndex + 1`，`key = "idea_$index"`）处理每个对象元素：
 *   1. 兼容 `"text"` 与 `"tag"` 任意先后顺序；
 *   2. 一旦开始读取 `"text"` 字符串，立即逐字触发 `onPartial`；若 `"text"` 先于 `"tag"` 到达，先以 `tag = ""` 即时吐字，
 *      待 `"tag"` 读完立即补发一次携带真实 `tag` 的 `onPartial`；
 *   3. 每个对象闭合 `}` 时，若 `text` 非空白且该 `key` 尚未发射，立即触发一次 `onCandidate(index, "idea_$index", tag.trim(), text.trim())`；
 *      空白项跳过不发卡，不打乱后续元素的原始下标；
 * - 完整解码 `\"`、`\\`、`\/`、`\n`、`\r`、`\t`、`\b`、`\f`、`\uXXXX`（含跨 chunk 拆分与代理对），半截转义绝不外泄；
 * - 递归跳过未知额外字段（含嵌套对象/数组/字符串/数字/布尔/null），不误退栈、不污染已追踪字段；
 * - 所有回调均为 `suspend`，绝不吞掉 `CancellationException`。
 */
internal class IncrementalJsonCandidates {
    private enum class LexState {
        BEFORE_ROOT,
        DEFAULT,
        IN_STRING,
        IN_PRIMITIVE,
        FINISHED
    }

    private enum class EscapeState {
        NORMAL,
        BACKSLASH,
        UNICODE_HEX
    }

    private enum class StringPurpose {
        ROOT_KEY,
        IDEA_KEY,
        RECOMMENDED_VALUE,
        IDEA_TEXT_VALUE,
        IDEA_TAG_VALUE,
        SKIP_OBJECT_KEY,
        SKIP_STRING
    }

    private enum class FrameKind {
        ROOT_OBJECT,
        IDEAS_ARRAY,
        IDEA_OBJECT,
        SKIP_OBJECT,
        SKIP_ARRAY
    }

    private enum class ObjectPhase {
        EXPECT_KEY_OR_END,
        EXPECT_COLON,
        EXPECT_VALUE,
        EXPECT_COMMA_OR_END
    }

    private enum class ArrayPhase {
        EXPECT_VALUE_OR_END,
        EXPECT_COMMA_OR_END
    }

    private class IdeaAccumulator(
        val cardIndex: Int,
        val cardKey: String
    ) {
        var text: String = ""
        var tag: String = ""
        var textStreamed: Boolean = false
        var lastEmittedTag: String = ""
    }

    private class Frame(
        val kind: FrameKind,
        val idea: IdeaAccumulator? = null
    ) {
        var objectPhase: ObjectPhase = ObjectPhase.EXPECT_KEY_OR_END
        var arrayPhase: ArrayPhase = ArrayPhase.EXPECT_VALUE_OR_END
        var pendingKey: String? = null
        var arrayIndex: Int = 0
    }

    private val stack = ArrayDeque<Frame>()
    private val emittedCardKeys = HashSet<String>()
    private val keyBuffer = StringBuilder()
    private val textBuffer = StringBuilder()
    private val tagBuffer = StringBuilder()

    private var lexState: LexState = LexState.BEFORE_ROOT
    private var stringPurpose: StringPurpose = StringPurpose.SKIP_STRING
    private var escapeState: EscapeState = EscapeState.NORMAL
    private var textStarted: Boolean = false
    private var unicodeCodeUnit: Int = 0
    private var unicodeHexCount: Int = 0
    private var unicodeInvalid: Boolean = false

    suspend fun feed(
        chunk: String,
        onPartial: suspend (StreamedReplyPartial) -> Unit = {},
        onCandidate: suspend (StreamedReplyCard) -> Unit
    ) {
        for (ch in chunk) {
            when (lexState) {
                LexState.FINISHED -> return
                LexState.BEFORE_ROOT -> {
                    if (ch == '{') {
                        stack.addLast(Frame(FrameKind.ROOT_OBJECT))
                        lexState = LexState.DEFAULT
                    }
                }
                LexState.IN_STRING -> processStringChar(ch, onPartial, onCandidate)
                LexState.IN_PRIMITIVE -> {
                    if (ch.isWhitespace()) {
                        lexState = LexState.DEFAULT
                    } else if (ch == ',' || ch == '}' || ch == ']' || ch == ':') {
                        lexState = LexState.DEFAULT
                        processDefaultChar(ch, onCandidate)
                    }
                }
                LexState.DEFAULT -> {
                    if (!ch.isWhitespace()) {
                        processDefaultChar(ch, onCandidate)
                    }
                }
            }
        }
    }

    private suspend fun processDefaultChar(
        ch: Char,
        onCandidate: suspend (StreamedReplyCard) -> Unit
    ) {
        val frame = stack.lastOrNull() ?: run {
            lexState = LexState.FINISHED
            return
        }
        when (frame.kind) {
            FrameKind.ROOT_OBJECT -> processObjectChar(frame, ch, isRoot = true, onCandidate = onCandidate)
            FrameKind.IDEA_OBJECT -> processObjectChar(frame, ch, isRoot = false, onCandidate = onCandidate)
            FrameKind.SKIP_OBJECT -> processSkipObjectChar(frame, ch)
            FrameKind.IDEAS_ARRAY -> processIdeasArrayChar(frame, ch)
            FrameKind.SKIP_ARRAY -> processSkipArrayChar(frame, ch)
        }
    }

    private suspend fun processObjectChar(
        frame: Frame,
        ch: Char,
        isRoot: Boolean,
        onCandidate: suspend (StreamedReplyCard) -> Unit
    ) {
        when (frame.objectPhase) {
            ObjectPhase.EXPECT_KEY_OR_END -> when (ch) {
                '"' -> startString(if (isRoot) StringPurpose.ROOT_KEY else StringPurpose.IDEA_KEY)
                '}' -> closeFrame(frame, onCandidate)
            }
            ObjectPhase.EXPECT_COLON -> if (ch == ':') {
                frame.objectPhase = ObjectPhase.EXPECT_VALUE
            }
            ObjectPhase.EXPECT_VALUE -> when (ch) {
                '"' -> {
                    val purpose = when {
                        isRoot && frame.pendingKey == RECOMMENDED_KEY &&
                            RECOMMENDED_KEY !in emittedCardKeys -> StringPurpose.RECOMMENDED_VALUE
                        !isRoot && frame.pendingKey == IDEA_TEXT_KEY &&
                            frame.idea != null &&
                            !frame.idea.textStreamed &&
                            frame.idea.cardKey !in emittedCardKeys -> StringPurpose.IDEA_TEXT_VALUE
                        !isRoot && frame.pendingKey == IDEA_TAG_KEY -> StringPurpose.IDEA_TAG_VALUE
                        else -> StringPurpose.SKIP_STRING
                    }
                    startString(purpose)
                }
                '{' -> stack.addLast(Frame(FrameKind.SKIP_OBJECT))
                '[' -> {
                    if (isRoot && frame.pendingKey == IDEAS_KEY) {
                        stack.addLast(Frame(FrameKind.IDEAS_ARRAY))
                    } else {
                        stack.addLast(Frame(FrameKind.SKIP_ARRAY))
                    }
                }
                else -> {
                    frame.objectPhase = ObjectPhase.EXPECT_COMMA_OR_END
                    frame.pendingKey = null
                    lexState = LexState.IN_PRIMITIVE
                }
            }
            ObjectPhase.EXPECT_COMMA_OR_END -> when (ch) {
                ',' -> {
                    frame.objectPhase = ObjectPhase.EXPECT_KEY_OR_END
                    frame.pendingKey = null
                }
                '}' -> closeFrame(frame, onCandidate)
            }
        }
    }

    private fun processSkipObjectChar(frame: Frame, ch: Char) {
        when (frame.objectPhase) {
            ObjectPhase.EXPECT_KEY_OR_END -> when (ch) {
                '"' -> startString(StringPurpose.SKIP_OBJECT_KEY)
                '}' -> popSkipFrame()
            }
            ObjectPhase.EXPECT_COLON -> if (ch == ':') {
                frame.objectPhase = ObjectPhase.EXPECT_VALUE
            }
            ObjectPhase.EXPECT_VALUE -> when (ch) {
                '"' -> {
                    frame.objectPhase = ObjectPhase.EXPECT_COMMA_OR_END
                    startString(StringPurpose.SKIP_STRING)
                }
                '{' -> stack.addLast(Frame(FrameKind.SKIP_OBJECT))
                '[' -> stack.addLast(Frame(FrameKind.SKIP_ARRAY))
                else -> {
                    frame.objectPhase = ObjectPhase.EXPECT_COMMA_OR_END
                    lexState = LexState.IN_PRIMITIVE
                }
            }
            ObjectPhase.EXPECT_COMMA_OR_END -> when (ch) {
                ',' -> frame.objectPhase = ObjectPhase.EXPECT_KEY_OR_END
                '}' -> popSkipFrame()
            }
        }
    }

    private fun processIdeasArrayChar(frame: Frame, ch: Char) {
        when (frame.arrayPhase) {
            ArrayPhase.EXPECT_VALUE_OR_END -> when (ch) {
                '{' -> {
                    val cardIndex = frame.arrayIndex + 1
                    frame.arrayIndex++
                    stack.addLast(
                        Frame(
                            kind = FrameKind.IDEA_OBJECT,
                            idea = IdeaAccumulator(cardIndex = cardIndex, cardKey = "$IDEA_KEY_PREFIX$cardIndex")
                        )
                    )
                }
                '[' -> {
                    frame.arrayIndex++
                    stack.addLast(Frame(FrameKind.SKIP_ARRAY))
                }
                '"' -> {
                    frame.arrayIndex++
                    startString(StringPurpose.SKIP_STRING)
                }
                ']' -> popSkipFrame()
                else -> {
                    frame.arrayIndex++
                    frame.arrayPhase = ArrayPhase.EXPECT_COMMA_OR_END
                    lexState = LexState.IN_PRIMITIVE
                }
            }
            ArrayPhase.EXPECT_COMMA_OR_END -> when (ch) {
                ',' -> frame.arrayPhase = ArrayPhase.EXPECT_VALUE_OR_END
                ']' -> popSkipFrame()
            }
        }
    }

    private fun processSkipArrayChar(frame: Frame, ch: Char) {
        when (frame.arrayPhase) {
            ArrayPhase.EXPECT_VALUE_OR_END -> when (ch) {
                '"' -> {
                    frame.arrayPhase = ArrayPhase.EXPECT_COMMA_OR_END
                    startString(StringPurpose.SKIP_STRING)
                }
                '{' -> stack.addLast(Frame(FrameKind.SKIP_OBJECT))
                '[' -> stack.addLast(Frame(FrameKind.SKIP_ARRAY))
                ']' -> popSkipFrame()
                else -> {
                    frame.arrayPhase = ArrayPhase.EXPECT_COMMA_OR_END
                    lexState = LexState.IN_PRIMITIVE
                }
            }
            ArrayPhase.EXPECT_COMMA_OR_END -> when (ch) {
                ',' -> frame.arrayPhase = ArrayPhase.EXPECT_VALUE_OR_END
                ']' -> popSkipFrame()
            }
        }
    }

    private fun startString(purpose: StringPurpose) {
        lexState = LexState.IN_STRING
        stringPurpose = purpose
        escapeState = EscapeState.NORMAL
        unicodeCodeUnit = 0
        unicodeHexCount = 0
        unicodeInvalid = false
        when (purpose) {
            StringPurpose.ROOT_KEY,
            StringPurpose.IDEA_KEY -> keyBuffer.setLength(0)
            StringPurpose.RECOMMENDED_VALUE,
            StringPurpose.IDEA_TEXT_VALUE -> {
                textBuffer.setLength(0)
                textStarted = false
            }
            StringPurpose.IDEA_TAG_VALUE -> tagBuffer.setLength(0)
            StringPurpose.SKIP_OBJECT_KEY,
            StringPurpose.SKIP_STRING -> Unit
        }
    }

    private suspend fun processStringChar(
        ch: Char,
        onPartial: suspend (StreamedReplyPartial) -> Unit,
        onCandidate: suspend (StreamedReplyCard) -> Unit
    ) {
        when (escapeState) {
            EscapeState.NORMAL -> when {
                ch == '\\' -> escapeState = EscapeState.BACKSLASH
                ch == '"' -> finishString(onPartial, onCandidate)
                else -> emitDecodedChar(ch, onPartial)
            }
            EscapeState.BACKSLASH -> {
                if (ch == 'u') {
                    escapeState = EscapeState.UNICODE_HEX
                    unicodeCodeUnit = 0
                    unicodeHexCount = 0
                    unicodeInvalid = false
                } else {
                    escapeState = EscapeState.NORMAL
                    val decoded = when (ch) {
                        '"' -> '"'
                        '\\' -> '\\'
                        '/' -> '/'
                        'b' -> '\b'
                        'f' -> '\u000C'
                        'n' -> '\n'
                        'r' -> '\r'
                        't' -> '\t'
                        else -> ch
                    }
                    emitDecodedChar(decoded, onPartial)
                }
            }
            EscapeState.UNICODE_HEX -> {
                val digit = hexDigitValue(ch)
                if (digit < 0) {
                    unicodeInvalid = true
                } else {
                    unicodeCodeUnit = (unicodeCodeUnit shl 4) or digit
                }
                unicodeHexCount++
                if (unicodeHexCount == 4) {
                    escapeState = EscapeState.NORMAL
                    if (!unicodeInvalid) {
                        emitDecodedChar(unicodeCodeUnit.toChar(), onPartial)
                    }
                }
            }
        }
    }

    private suspend fun emitDecodedChar(
        ch: Char,
        onPartial: suspend (StreamedReplyPartial) -> Unit
    ) {
        when (stringPurpose) {
            StringPurpose.ROOT_KEY,
            StringPurpose.IDEA_KEY -> keyBuffer.append(ch)
            StringPurpose.RECOMMENDED_VALUE -> {
                if (!textStarted) {
                    if (ch.isWhitespace()) return
                    textStarted = true
                }
                textBuffer.append(ch)
                onPartial(
                    StreamedReplyPartial(
                        index = RECOMMENDED_INDEX,
                        key = RECOMMENDED_KEY,
                        tag = RECOMMENDED_TAG,
                        text = textBuffer.toString()
                    )
                )
            }
            StringPurpose.IDEA_TEXT_VALUE -> {
                val idea = stack.lastOrNull()?.idea ?: return
                if (!textStarted) {
                    if (ch.isWhitespace()) return
                    textStarted = true
                }
                textBuffer.append(ch)
                val currentTag = idea.tag
                idea.textStreamed = true
                idea.lastEmittedTag = currentTag
                onPartial(
                    StreamedReplyPartial(
                        index = idea.cardIndex,
                        key = idea.cardKey,
                        tag = currentTag,
                        text = textBuffer.toString()
                    )
                )
            }
            StringPurpose.IDEA_TAG_VALUE -> tagBuffer.append(ch)
            StringPurpose.SKIP_OBJECT_KEY,
            StringPurpose.SKIP_STRING -> Unit
        }
    }

    private suspend fun finishString(
        onPartial: suspend (StreamedReplyPartial) -> Unit,
        onCandidate: suspend (StreamedReplyCard) -> Unit
    ) {
        lexState = LexState.DEFAULT
        val purpose = stringPurpose
        stringPurpose = StringPurpose.SKIP_STRING
        val frame = stack.lastOrNull() ?: return
        when (purpose) {
            StringPurpose.ROOT_KEY,
            StringPurpose.IDEA_KEY -> {
                frame.pendingKey = keyBuffer.toString()
                frame.objectPhase = ObjectPhase.EXPECT_COLON
            }
            StringPurpose.SKIP_OBJECT_KEY -> {
                frame.objectPhase = ObjectPhase.EXPECT_COLON
            }
            StringPurpose.RECOMMENDED_VALUE -> {
                val trimmed = textBuffer.toString().trim()
                textBuffer.setLength(0)
                textStarted = false
                frame.objectPhase = ObjectPhase.EXPECT_COMMA_OR_END
                frame.pendingKey = null
                if (trimmed.isNotEmpty() && emittedCardKeys.add(RECOMMENDED_KEY)) {
                    onCandidate(
                        StreamedReplyCard(
                            index = RECOMMENDED_INDEX,
                            key = RECOMMENDED_KEY,
                            tag = RECOMMENDED_TAG,
                            text = trimmed
                        )
                    )
                }
            }
            StringPurpose.IDEA_TEXT_VALUE -> {
                val idea = frame.idea
                if (idea != null) {
                    idea.text = textBuffer.toString()
                }
                textBuffer.setLength(0)
                textStarted = false
                frame.objectPhase = ObjectPhase.EXPECT_COMMA_OR_END
                frame.pendingKey = null
            }
            StringPurpose.IDEA_TAG_VALUE -> {
                val trimmedTag = tagBuffer.toString().trim()
                tagBuffer.setLength(0)
                frame.objectPhase = ObjectPhase.EXPECT_COMMA_OR_END
                frame.pendingKey = null
                val idea = frame.idea
                if (idea != null) {
                    idea.tag = trimmedTag
                    if (idea.textStreamed && idea.cardKey !in emittedCardKeys && trimmedTag != idea.lastEmittedTag) {
                        idea.lastEmittedTag = trimmedTag
                        onPartial(
                            StreamedReplyPartial(
                                index = idea.cardIndex,
                                key = idea.cardKey,
                                tag = trimmedTag,
                                text = idea.text
                            )
                        )
                    }
                }
            }
            StringPurpose.SKIP_STRING -> onContainerClosed()
        }
    }

    private suspend fun closeFrame(
        frame: Frame,
        onCandidate: suspend (StreamedReplyCard) -> Unit
    ) {
        if (frame.kind == FrameKind.IDEA_OBJECT) {
            val idea = frame.idea
            if (idea != null) {
                val finalText = idea.text.trim()
                val finalTag = idea.tag.trim()
                if (finalText.isNotEmpty() && emittedCardKeys.add(idea.cardKey)) {
                    onCandidate(
                        StreamedReplyCard(
                            index = idea.cardIndex,
                            key = idea.cardKey,
                            tag = finalTag,
                            text = finalText
                        )
                    )
                }
            }
        }
        stack.removeLast()
        onContainerClosed()
    }

    private fun popSkipFrame() {
        stack.removeLast()
        onContainerClosed()
    }

    private fun onContainerClosed() {
        val parent = stack.lastOrNull()
        if (parent == null) {
            lexState = LexState.FINISHED
            return
        }
        when (parent.kind) {
            FrameKind.ROOT_OBJECT,
            FrameKind.IDEA_OBJECT,
            FrameKind.SKIP_OBJECT -> {
                parent.objectPhase = ObjectPhase.EXPECT_COMMA_OR_END
                parent.pendingKey = null
            }
            FrameKind.IDEAS_ARRAY,
            FrameKind.SKIP_ARRAY -> {
                parent.arrayPhase = ArrayPhase.EXPECT_COMMA_OR_END
            }
        }
    }

    private fun hexDigitValue(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> -1
    }

    companion object {
        private const val RECOMMENDED_INDEX = 0
        private const val RECOMMENDED_KEY = "recommended"
        private const val RECOMMENDED_TAG = "推荐"
        private const val IDEAS_KEY = "ideas"
        private const val IDEA_TEXT_KEY = "text"
        private const val IDEA_TAG_KEY = "tag"
        private const val IDEA_KEY_PREFIX = "idea_"
    }
}
