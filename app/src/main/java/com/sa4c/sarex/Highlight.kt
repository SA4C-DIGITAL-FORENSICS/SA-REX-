package com.sa4c.sarex

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

// order matters: strings first, so that # or // inside quotes is not read as a comment
private val TOKENS = Regex(
    "(\"(?:\\\\.|[^\"\\\\\n])*\")|(#[^\n]*|//[^\n]*|<!--.*?-->)|" +
        "(</?[A-Za-z][\\w.:-]*|/?>|(?<![\\w.])\\.[a-z][a-z-]+\\b)|" +
        "(\\b(?:public|private|protected|static|final|class|void|int|long|boolean|return|new|if|else|for|while|import|package|true|false|null|invoke-[a-z/-]+|const(?:[/-][\\w/-]+)?|move(?:[/-][\\w/-]+)?|goto)\\b)|" +
        "(\\b(?:0x[0-9a-fA-F]+|\\d+)\\b)")
private val COLORS = listOf(Color(0xFF9CDC7C), Color(0xFF7A8499), Color(0xFF5CA8FF), Color(0xFFD38CFF), Color(0xFFFFB86C))

fun highlight(text: String): AnnotatedString = buildAnnotatedString {
    append(text)
    if (text.length <= 60_000) TOKENS.findAll(text).forEach { match ->
        val group = (1..5).first { match.groups[it] != null }
        addStyle(SpanStyle(color = COLORS[group - 1]), match.range.first, match.range.last + 1)
    }
}

object CodeColors : VisualTransformation {
    override fun filter(text: AnnotatedString) = TransformedText(highlight(text.text), OffsetMapping.Identity)
}

/** Undo and redo stacks of whole-document snapshots. */
class History<T>(private val limit: Int = 40) {
    private val past = ArrayDeque<T>()
    private val future = ArrayDeque<T>()
    fun record(before: T) {
        past.addLast(before)
        if (past.size > limit) past.removeFirst()
        future.clear()
    }
    fun undo(current: T): T? = past.removeLastOrNull()?.also { future.addLast(current) }
    fun redo(current: T): T? = future.removeLastOrNull()?.also { past.addLast(current) }
}
