// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import com.intellij.lexer.LexerBase
import com.intellij.psi.tree.IElementType

/**
 * The base of the lexers of Tazel's text files. A token never depends on text before it other than through [Token.state]
 * of the one before, so the IDE can restart at any token. Every character belongs to a token; broken and unfinished
 * text is a token too, never an error.
 */
abstract class TazelTextLexer : LexerBase() {
    /** A token from where [scan] was asked to [end], and the state after it. */
    protected class Token(val type: IElementType, val end: Int, val state: Int)

    private var buffer: CharSequence = ""
    private var limit = 0
    private var tokenStart = 0
    private var token: Token? = null
    private var state = 0

    /** The token at [from], before [length]; [state] is 0 at the start of a file. It must end after [from]. */
    protected abstract fun scan(from: Int, state: Int): Token

    /** Forgets what was remembered of the last buffer. */
    protected open fun reset() = Unit

    /** How far the buffer is read. */
    protected val length: Int get() = limit

    /** The character at [index], or NUL past the end. */
    protected fun at(index: Int): Char = if (index < limit) buffer[index] else '\u0000'

    protected fun text(start: Int, end: Int): String = buffer.subSequence(start, end).toString()

    protected fun startsWith(from: Int, prefix: String): Boolean = prefix.indices.all { at(from + it) == prefix[it] }

    /** The first index from [from] that [belongs] does not take. */
    protected inline fun skip(from: Int, belongs: (Char) -> Boolean): Int {
        var index = from
        while (index < length && belongs(at(index))) index++
        return index
    }

    /** After the `#>` that ends the comment opened at [from], or the end of the text. */
    protected fun commentEnd(from: Int): Int {
        var index = from + 2
        while (index < limit && !startsWith(index, "#>")) index++
        return minOf(index + 2, limit)
    }

    /** One character, or both halves of a surrogate pair. */
    protected fun characterEnd(from: Int): Int =
        if (at(from).isHighSurrogate() && at(from + 1).isLowSurrogate()) from + 2 else from + 1

    override fun start(buffer: CharSequence, startOffset: Int, endOffset: Int, initialState: Int) {
        this.buffer = buffer
        limit = endOffset
        state = initialState
        tokenStart = startOffset
        reset()
        locate()
    }

    override fun advance() {
        val current = token ?: return
        tokenStart = current.end
        state = current.state
        locate()
    }

    private fun locate() {
        token = if (tokenStart < limit) scan(tokenStart, state) else null
    }

    /** The state before the current token. */
    override fun getState(): Int = state

    override fun getTokenType(): IElementType? = token?.type

    override fun getTokenStart(): Int = tokenStart

    override fun getTokenEnd(): Int = token?.end ?: tokenStart

    override fun getBufferSequence(): CharSequence = buffer

    override fun getBufferEnd(): Int = limit

    protected companion object {
        fun isAsciiLetter(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z'

        fun isQuote(c: Char): Boolean = c == '"' || c == '\'' || c == '`'
    }
}
