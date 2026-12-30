package dev.aichan.companion.core.perform

/**
 * Strips `[tag]`s from a streamed reply and cuts it into sentences. Use one instance per reply.
 * How the reply is split into deltas never changes the result, so a sentence is
 * released only once the character after its end mark has arrived.
 */
class ReplyParser {
    private val text = StringBuilder()
    private var tag: StringBuilder? = null
    private var mood: Mood? = null
    private var moodUnsaid = false
    private val gestures = mutableListOf<Gesture>()
    private val ready = mutableListOf<Segment>()

    private enum class End { NONE, ASCII, CJK }

    private var end = End.NONE

    fun feed(delta: String): List<Segment> {
        delta.forEach(::accept)
        return drain()
    }

    fun finish(): List<Segment> {
        tag = null // a tag cut off mid-word is not speech
        if (text.isNotBlank() || gestures.isNotEmpty() || moodUnsaid) emit()
        return drain()
    }

    private fun drain() = ready.toList().also { ready.clear() }

    private fun accept(c: Char) {
        val open = tag
        when {
            open == null -> if (c == '[') tag = StringBuilder() else addText(c)
            c == ']' && open.isNotBlank() -> {
                tag = null
                applyTag(open.toString().trim())
            }
            isTagChar(c, open) -> open.append(c)
            else -> { // not tag-shaped after all, such as "[1]"
                tag = null
                addText('[')
                open.forEach(::addText)
                accept(c)
            }
        }
    }

    private fun isTagChar(c: Char, open: CharSequence) = open.length < MAX_TAG &&
        (c.isLetter() || c == ' ' || (open.isNotBlank() && (c.isDigit() || c == '_' || c == '-')))

    private fun applyTag(name: String) {
        if (end != End.NONE) cut()
        Gesture.entries.find { it.name.equals(name, ignoreCase = true) }?.let { gestures += it }
        val next = Mood.entries.find { it.name.equals(name, ignoreCase = true) } ?: return
        if (next == mood) return
        cut() // what came before was said in the old mood
        mood = next
        moodUnsaid = true
    }

    private fun addText(c: Char) {
        if (end != End.NONE && c !in ENDS && c !in CLOSERS) {
            // "3.14", "deepseek.com": an ASCII mark ends a sentence only before a space or non-ASCII text.
            if (end == End.ASCII && c.code < 128 && !c.isWhitespace()) end = End.NONE else cut()
        }
        if (c == '\n') cut()
        if (c.isWhitespace()) {
            if (text.isNotEmpty() && !text.last().isWhitespace()) text.append(' ')
            return
        }
        text.append(c)
        if (c in ENDS) end = if (c.code < 128 && end != End.CJK) End.ASCII else End.CJK
    }

    // shortcut: "Mr. Smith" is cut after "Mr."; add an abbreviation list if it is heard in practice.
    private fun cut() {
        end = End.NONE
        if (text.any(Char::isLetter)) emit() // "1." or "……" alone stays with the sentence after it
    }

    private fun emit() {
        ready += Segment(text.trim().toString(), mood, gestures.toList())
        text.clear()
        gestures.clear()
        moodUnsaid = false
    }

    private companion object {
        const val MAX_TAG = 24
        const val ENDS = ".!?。！？…；"
        const val CLOSERS = "\"')”’）」』】》"
    }
}
