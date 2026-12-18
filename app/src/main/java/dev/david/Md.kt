package dev.david

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser

/**
 * Just enough markdown to read a skill: headings, paragraphs, bullets, quotes, fenced
 * code, and inline bold / italic / code.
 *
 * Markers are stripped rather than rendered. Getting `#` or backticks on screen would be
 * worse than not supporting the syntax at all, and everything here is a reading surface.
 */
@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
) {
    // The parser in 0.7.18 has no table support: a GFM table arrives as stray fragments, one
    // per line. Tables are pulled out of the source first and drawn as aligned rows.
    val parts = remember(text) { splitTables(text) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        parts.forEach { part ->
            if (part.table) {
                Text(
                    part.text.trim().lines().joinToString("\n") { row ->
                        row
                            .trim()
                            .trim('|')
                            .split('|')
                            .joinToString("   ") { cell -> cell.trim() }
                    },
                    style = style.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                )
            } else {
                MarkdownBlocks(part.text, style)
            }
        }
    }
}

/** The |---|:--| line that only tells the parser which cells are headers. */
private fun isSeparator(row: String): Boolean {
    val cells = row.trim().trim('|').split('|')
    return cells.isNotEmpty() && cells.all { it.trim().matches(Regex(":?-{2,}:?")) }
}

private data class Part(
    val text: String,
    val table: Boolean,
)

/** A table is a run of lines with at least two pipes; everything else is markdown. */
private fun splitTables(text: String): List<Part> {
    val parts = mutableListOf<Part>()
    val buffer = StringBuilder()
    var inTable = false

    fun flush() {
        if (buffer.isNotBlank()) parts += Part(buffer.toString(), inTable)
        buffer.setLength(0)
    }
    text.lineSequence().forEach { line ->
        val tableLine = line.count { it == '|' } >= 2
        if (tableLine != inTable) {
            flush()
            inTable = tableLine
        }
        buffer.appendLine(line)
    }
    flush()
    return parts
}

@Composable
private fun MarkdownBlocks(
    text: String,
    style: TextStyle,
) {
    val root =
        remember(text) {
            MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(text)
        }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        root.children.forEach { block -> Block(block, text, style) }
    }
}

@Composable
private fun Block(
    node: ASTNode,
    source: String,
    style: TextStyle,
) {
    when (node.type) {
        MarkdownElementTypes.ATX_1,
        MarkdownElementTypes.ATX_2,
        MarkdownElementTypes.ATX_3,
        MarkdownElementTypes.ATX_4,
        MarkdownElementTypes.SETEXT_1,
        MarkdownElementTypes.SETEXT_2,
        ->
            Text(
                headingText(node, source),
                style =
                    when (node.type) {
                        MarkdownElementTypes.ATX_1, MarkdownElementTypes.SETEXT_1 ->
                            style.copy(fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
                        MarkdownElementTypes.ATX_2, MarkdownElementTypes.SETEXT_2 ->
                            style.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                        MarkdownElementTypes.ATX_3 ->
                            style.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        else -> style.copy(fontWeight = FontWeight.SemiBold)
                    },
            )

        MarkdownElementTypes.CODE_FENCE -> {
            val code =
                node
                    .getTextInNode(source)
                    .toString()
                    .trim('\n')
                    .lines()
                    .drop(1)
                    .dropLast(1)
                    .joinToString("\n")
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    code.ifBlank { node.getTextInNode(source).toString().trim('\n') },
                    modifier = Modifier.padding(12.dp),
                    style = style.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                )
            }
        }

        MarkdownElementTypes.BLOCK_QUOTE ->
            Row(Modifier.fillMaxWidth()) {
                Text("▎", color = MaterialTheme.colorScheme.primary)
                Column(Modifier.padding(start = 8.dp)) {
                    node.children.forEach { Block(it, source, style) }
                }
            }

        MarkdownElementTypes.UNORDERED_LIST, MarkdownElementTypes.ORDERED_LIST ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                node.children.forEachIndexed { index, item ->
                    val bullet =
                        if (node.type == MarkdownElementTypes.ORDERED_LIST) "${index + 1}." else "•"
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            bullet,
                            modifier = Modifier.width(22.dp),
                            style = style,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ItemText(item, source, style)
                    }
                }
            }

        MarkdownElementTypes.PARAGRAPH ->
            Text(inline(node, source), style = style)

        MarkdownTokenTypes.EOL -> Unit

        else ->
            if (node.children.isEmpty()) {
                val raw = node.getTextInNode(source).toString()
                if (raw.isNotBlank()) Text(normalize(raw), style = style)
            } else {
                node.children.forEach { Block(it, source, style) }
            }
    }
}

@Composable
private fun ItemText(
    item: ASTNode,
    source: String,
    style: TextStyle,
) {
    val blocks = item.children.filter { it.type == MarkdownElementTypes.PARAGRAPH }
    if (blocks.isEmpty()) {
        Text(normalize(flatten(item, source)), style = style)
    } else {
        blocks.forEach { Text(inline(it, source), style = style) }
    }
}

private fun headingText(
    node: ASTNode,
    source: String,
): String = normalize(flatten(node, source)).trimStart('#').trim()

private fun inline(
    node: ASTNode,
    source: String,
): AnnotatedString =
    buildAnnotatedString {
        appendInline(node, source)
    }

private fun AnnotatedString.Builder.appendInline(
    node: ASTNode,
    source: String,
) {
    when (node.type) {
        MarkdownElementTypes.STRONG ->
            styled(flatten(node, source).strip("**", "__"), SpanStyle(fontWeight = FontWeight.SemiBold))

        MarkdownElementTypes.EMPH ->
            styled(flatten(node, source).strip("*", "_"), SpanStyle(fontStyle = FontStyle.Italic))

        MarkdownElementTypes.CODE_SPAN ->
            styled(
                flatten(node, source).strip("`"),
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    background = Color.Gray.copy(alpha = 0.25f),
                ),
            )

        MarkdownElementTypes.LINK_TEXT ->
            styled(flatten(node, source).strip("[", "]"), SpanStyle(textDecoration = TextDecoration.Underline))

        else ->
            if (node.children.isEmpty()) {
                append(normalize(node.getTextInNode(source).toString()))
            } else {
                node.children.forEach { appendInline(it, source) }
            }
    }
}

private fun AnnotatedString.Builder.styled(
    text: String,
    style: SpanStyle,
) {
    val start = length
    append(normalize(text))
    addStyle(style, start, length)
}

private fun flatten(
    node: ASTNode,
    source: String,
): String =
    if (node.children.isEmpty()) {
        node.getTextInNode(source).toString()
    } else {
        node.children.joinToString("") { flatten(it, source) }
    }

private fun String.strip(vararg markers: String): String {
    var text = this
    for (marker in markers) text = text.replace(marker, "")
    return text
}

/** Markdown is written with hard-wrapped lines; a phone should reflow them. */
private fun normalize(text: String): String = text.replace(Regex("\\s*\\n\\s*"), " ").replace(Regex(" {2,}"), " ")
