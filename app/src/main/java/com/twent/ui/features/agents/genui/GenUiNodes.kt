@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.twent.ui.features.agents.genui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.twent.ui.features.agents.genui.GenUiLangParser.ActionStep
import com.twent.ui.features.agents.genui.GenUiLangParser.Expr
import kotlinx.coroutines.launch

// ═══════════════════════════════════════════════════════════════════════════
// Layout nodes
// ═══════════════════════════════════════════════════════════════════════════

@Composable
internal fun CardContainer(
    children: List<*>,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit,
    variant: String,
    direction: String,
    gap: Dp,
    align: Alignment.Vertical,
    justify: Arrangement.Horizontal
) {
    val (bg, border) = when (variant) {
        "sunk" -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f) to null
        "clear" -> Color.Transparent to null
        else -> MaterialTheme.colorScheme.surface to BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    Surface(
        color = bg,
        tonalElevation = if (variant == "card") 1.dp else 0.dp,
        shape = RoundedCornerShape(12.dp),
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        if (direction == "row") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = if (gap == 0.dp) justify else Arrangement.spacedBy(gap),
                verticalAlignment = align
            ) {
                children.forEach { RenderAny(it, ctx, onAction) }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = if (gap == 0.dp) Arrangement.Top else Arrangement.spacedBy(gap)
            ) {
                children.forEach { RenderAny(it, ctx, onAction) }
            }
        }
    }
}

@Composable
internal fun CardHeaderNode(title: String, subtitle: String?) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun StackContainer(
    children: List<*>,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit,
    direction: String,
    gap: Dp,
    align: Alignment.Vertical,
    justify: Arrangement.Horizontal,
    wrap: Boolean
) {
    if (direction == "row") {
        if (wrap) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (gap == 0.dp) justify else Arrangement.spacedBy(gap),
                verticalArrangement = if (gap == 0.dp) Arrangement.Top else Arrangement.spacedBy(gap)
            ) {
                children.forEach { RenderAny(it, ctx, onAction) }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (gap == 0.dp) justify else Arrangement.spacedBy(gap),
                verticalAlignment = align
            ) {
                children.forEach { RenderAny(it, ctx, onAction) }
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = if (gap == 0.dp) Arrangement.Top else Arrangement.spacedBy(gap)
        ) {
            children.forEach { RenderAny(it, ctx, onAction) }
        }
    }
}

@Composable
internal fun SectionBlock(
    title: String,
    children: List<*>,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            children.forEach { RenderAny(it, ctx, onAction) }
        }
    }
}

@Composable
internal fun SectionItemNode(
    label: String,
    value: Any?,
    children: List<*>,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 80.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            if (value != null) {
                Text(
                    stringify(value),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            children.forEach { RenderAny(it, ctx, onAction) }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Content nodes
// ═══════════════════════════════════════════════════════════════════════════

@Composable
internal fun TextContentNode(raw: Any?, variant: String) {
    val color = when (variant) {
        "info" -> MaterialTheme.colorScheme.primary
        "success" -> Color(0xFF1B5E20)
        "warning" -> Color(0xFFE65100)
        "danger" -> MaterialTheme.colorScheme.error
        "sunk" -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }
    val style = when (variant) {
        "small" -> MaterialTheme.typography.bodySmall
        "large" -> MaterialTheme.typography.titleLarge
        "large-heavy" -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
        "h1" -> MaterialTheme.typography.headlineMedium
        "h2" -> MaterialTheme.typography.headlineSmall
        "h3" -> MaterialTheme.typography.titleLarge
        else -> MaterialTheme.typography.bodyMedium
    }
    Text(
        text = stringify(raw),
        style = style,
        color = color
    )
}

@Composable
internal fun MarkdownNode(md: String) {
    // Lightweight inline markdown renderer: supports # / ## / ###, **bold**,
    // *italic*, `code`, lists (- / 1.), and ```fenced``` blocks. For full
    // CommonMark, the host can swap in a third-party renderer.
    val blocks = remember(md) { parseMarkdown(md) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        blocks.forEach { blk -> RenderMarkdownBlock(blk) }
    }
}

private sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Para(val spans: List<MdSpan>) : MdBlock()
    data class Code(val lang: String, val code: String) : MdBlock()
    data class Bullet(val items: List<List<MdSpan>>) : MdBlock()
    data class Numbered(val items: List<List<MdSpan>>) : MdBlock()
    class Hr : MdBlock()
}

private sealed class MdSpan {
    data class Txt(val s: String, val bold: Boolean = false, val italic: Boolean = false, val mono: Boolean = false) : MdSpan()
}

private fun parseMarkdown(src: String): List<MdBlock> {
    val out = mutableListOf<MdBlock>()
    val lines = src.lines()
    val numberedListStart = Regex("^\\d+\\.\\s")
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        when {
            line.startsWith("```") -> {
                val lang = line.removePrefix("```").trim()
                val sb = StringBuilder()
                i++
                while (i < lines.size && !lines[i].startsWith("```")) {
                    sb.appendLine(lines[i])
                    i++
                }
                if (i < lines.size) i++ // skip closing fence
                out.add(MdBlock.Code(lang, sb.toString().trimEnd()))
            }
            line.startsWith("# ") -> { out.add(MdBlock.Heading(1, line.removePrefix("# ").trim())); i++ }
            line.startsWith("## ") -> { out.add(MdBlock.Heading(2, line.removePrefix("## ").trim())); i++ }
            line.startsWith("### ") -> { out.add(MdBlock.Heading(3, line.removePrefix("### ").trim())); i++ }
            line.startsWith("---") -> { out.add(MdBlock.Hr()); i++ }
            line.startsWith("- ") || line.startsWith("* ") -> {
                val items = mutableListOf<List<MdSpan>>()
                while (i < lines.size && (lines[i].startsWith("- ") || lines[i].startsWith("* "))) {
                    items.add(parseInline(lines[i].substring(2)))
                    i++
                }
                out.add(MdBlock.Bullet(items))
            }
            numberedListStart.containsMatchIn(line) -> {
                val items = mutableListOf<List<MdSpan>>()
                while (i < lines.size && numberedListStart.containsMatchIn(lines[i])) {
                    val text = lines[i].replace(numberedListStart, "")
                    items.add(parseInline(text))
                    i++
                }
                out.add(MdBlock.Numbered(items))
            }
            line.isBlank() -> i++
            else -> {
                val sb = StringBuilder()
                while (i < lines.size && lines[i].isNotBlank() &&
                        !lines[i].startsWith("#") && !lines[i].startsWith("```") &&
                        !lines[i].startsWith("- ") && !lines[i].startsWith("* ") &&
                        !numberedListStart.containsMatchIn(lines[i]) && lines[i] != "---"
                ) {
                    if (sb.isNotEmpty()) sb.append('\n')
                    sb.append(lines[i])
                    i++
                }
                out.add(MdBlock.Para(parseInline(sb.toString())))
            }
        }
    }
    return out
}

private fun parseInline(text: String): List<MdSpan> {
    val out = mutableListOf<MdSpan>()
    val sb = StringBuilder()
    var i = 0
    var bold = false
    var italic = false
    var mono = false
    fun flush() {
        if (sb.isNotEmpty()) {
            out.add(MdSpan.Txt(sb.toString(), bold, italic, mono))
            sb.clear()
        }
    }
    while (i < text.length) {
        val c = text[i]
        when {
            c == '*' && i + 1 < text.length && text[i + 1] == '*' -> {
                flush(); bold = !bold; i += 2
            }
            c == '*' -> {
                flush(); italic = !italic; i++
            }
            c == '`' -> {
                flush(); mono = !mono; i++
            }
            else -> { sb.append(c); i++ }
        }
    }
    flush()
    return out
}

@Composable
private fun RenderMarkdownBlock(block: MdBlock) {
    when (block) {
        is MdBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                else -> MaterialTheme.typography.titleMedium
            }
            Text(text = block.text, style = style, fontWeight = FontWeight.SemiBold)
        }
        is MdBlock.Para -> Text(text = renderInline(block.spans))
        is MdBlock.Code -> CodeBlockNode(block.code, block.lang)
        is MdBlock.Bullet -> {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                block.items.forEach { item ->
                    Row {
                        Text("• ", style = MaterialTheme.typography.bodyMedium)
                        Text(text = renderInline(item), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        is MdBlock.Numbered -> {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                block.items.forEachIndexed { idx, item ->
                    Row {
                        Text("${idx + 1}. ", style = MaterialTheme.typography.bodyMedium)
                        Text(text = renderInline(item), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        is MdBlock.Hr -> HorizontalDivider()
    }
}

@Composable
private fun renderInline(spans: List<MdSpan>): AnnotatedString = buildAnnotatedString {
    for (s in spans) {
        if (s !is MdSpan.Txt) continue
        withStyle(
            SpanStyle(
                fontWeight = if (s.bold) FontWeight.Bold else null,
                fontStyle = if (s.italic) androidx.compose.ui.text.font.FontStyle.Italic else null,
                fontFamily = if (s.mono) FontFamily.Monospace else null
            )
        ) {
            append(s.s)
        }
    }
}

@Composable
internal fun CalloutNode(type: String, title: String, body: String) {
    val (bg, fg) = calloutColors(type)
    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (title.isNotEmpty()) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = fg
                )
            }
            if (body.isNotEmpty()) {
                Text(body, style = MaterialTheme.typography.bodyMedium, color = fg)
            }
        }
    }
}

@Composable
internal fun TextCalloutNode(type: String, text: String) {
    val (bg, fg) = calloutColors(type)
    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = fg,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

private fun calloutColors(type: String): Pair<Color, Color> = when (type) {
    "success" -> Color(0xFF1B5E20) to Color(0xFFC8E6C9)
    "warning" -> Color(0xFFE65100) to Color(0xFFFFE0B2)
    "error" -> Color(0xFFB71C1C) to Color(0xFFFFCDD2)
    else -> Color(0xFF0D47A1) to Color(0xFFBBDEFB)
}

@Composable
internal fun ImageNode(src: String, alt: String, aspectRatio: String?) {
    val ar = aspectRatio?.let { parseAspectRatio(it) } ?: 16f / 9f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(ar)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        // Coil/Glide not bundled; render a placeholder.
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("🖼", style = MaterialTheme.typography.headlineMedium)
            if (alt.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(alt, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Text(src.take(60), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ImageBlockNode(src: String, alt: String, caption: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ImageNode(src, alt, null)
        if (!caption.isNullOrEmpty()) {
            Text(
                caption,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun ImageGalleryNode(items: List<Map<*, *>>) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 4.dp)
    ) {
        items(items.size) { i ->
            val m = items[i]
            val src = m["src"]?.toString() ?: ""
            val alt = m["alt"]?.toString() ?: ""
            Box(
                modifier = Modifier
                    .width(160.dp)
                    .aspectRatio(1f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clip(RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🖼", style = MaterialTheme.typography.titleLarge)
                    if (alt.isNotEmpty()) {
                        Text(alt, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun CodeBlockNode(code: String, lang: String?) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!lang.isNullOrEmpty()) {
                Text(lang, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                code,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
internal fun StatusBadgeNode(text: String, level: String) {
    val (bg, fg) = calloutColors(level)
    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
        Text(
            text = text,
            color = fg,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
internal fun TagNode(text: String, level: String) {
    val (bg, fg) = when (level) {
        "success" -> Color(0xFF1B5E20) to Color(0xFFC8E6C9)
        "warning" -> Color(0xFFE65100) to Color(0xFFFFE0B2)
        "error" -> Color(0xFFB71C1C) to Color(0xFFFFCDD2)
        "info" -> Color(0xFF0D47A1) to Color(0xFFBBDEFB)
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, shape = RoundedCornerShape(12.dp)) {
        Text(
            text,
            color = fg,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
internal fun TagBlockNode(raw: List<*>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        raw.forEach { item ->
            val (text, level) = when (item) {
                is Map<*, *> -> {
                    val args = item["args"] as? List<*>
                    val t = (args?.getOrNull(0) ?: item["text"])?.toString() ?: ""
                    val l = (args?.getOrNull(1) ?: item["level"])?.toString() ?: "neutral"
                    t to l
                }
                is String -> item to "neutral"
                else -> "" to "neutral"
            }
            if (text.isNotEmpty()) TagNode(text, level)
        }
    }
}

@Composable
internal fun ListBlockNode(
    raw: Any?,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    // The LLM may pass either:
    //   - List of strings:                ["Apple", "Banana"]
    //   - List of maps:                   [{label, value?, children?}, ...]
    //   - Nested component calls:         [SomeComponent("..."), ...]
    //
    // Treat the first two cases as the "data" path, and the third as the
    // "live components" path. Critically, do NOT do an unchecked cast to
    // `List<Map<...>>` — that would silently pass a String list through
    // and crash later with `String cannot be cast to Map` when we call
    // `containsKey` on the String.
    val rawList = (raw as? List<*>) ?: return
    val asMaps: List<Map<String, Any?>> = rawList.filterIsInstance<Map<*, *>>().map { m ->
        @Suppress("UNCHECKED_CAST")
        m as Map<String, Any?>
    }
    if (asMaps.isNotEmpty() && asMaps.all { it.containsKey("label") || it.containsKey("value") || it.containsKey("children") }) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            asMaps.forEach { item ->
                SectionItemNode(
                    label = item["label"]?.toString() ?: "",
                    value = item["value"],
                    children = (item["children"] as? List<*>) ?: emptyList<Any?>(),
                    ctx = ctx,
                    onAction = onAction
                )
            }
        }
    } else {
        val strs = rawList.mapNotNull { it?.toString() }
        if (strs.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                strs.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
        } else {
            // Otherwise treat as a list of nested component calls.
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                rawList.forEach { RenderAny(it, ctx, onAction) }
            }
        }
    }
}

@Composable
internal fun FollowUpBlockNode(
    suggestions: List<String>,
    onAction: (ActionEvent) -> Unit
) {
    if (suggestions.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Follow up",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        suggestions.forEach { s ->
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        onAction(ActionEvent(
                            type = BuiltinActionType.CONTINUE_CONVERSATION,
                            params = mapOf("suggestion" to s),
                            humanFriendlyMessage = s
                        ))
                    }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "›",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    Text(
                        s,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
internal fun FollowUpItemNode(text: String, onAction: (ActionEvent) -> Unit) {
    AssistChip(
        onClick = {
            onAction(ActionEvent(
                type = BuiltinActionType.CONTINUE_CONVERSATION,
                params = mapOf("suggestion" to text),
                humanFriendlyMessage = text
            ))
        },
        label = { Text(text) }
    )
}

// ═══════════════════════════════════════════════════════════════════════════
// Data nodes (tables + charts)
// ═══════════════════════════════════════════════════════════════════════════

@Composable
internal fun TableBlock(cols: List<Pair<String, String>>, rows: List<Map<String, Any?>>, compact: Boolean = false) {
    if (cols.isEmpty()) return
    val cellPad = if (compact) 6.dp else 10.dp
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(horizontal = cellPad, vertical = cellPad)
            ) {
                cols.forEach { (title, _) ->
                    Text(
                        title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            rows.forEachIndexed { i, row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (i % 2 == 0) Color.Transparent
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
                        )
                        .padding(horizontal = cellPad, vertical = cellPad)
                ) {
                    cols.forEach { (_, field) ->
                        Text(
                            row[field]?.toString() ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

private val ChartPalette = listOf(
    Color(0xFF1F77B4), Color(0xFFFF7F0E), Color(0xFF2CA02C),
    Color(0xFFD62728), Color(0xFF9467BD), Color(0xFF8C564B),
    Color(0xFFE377C2), Color(0xFF7F7F7F), Color(0xFFBCBD22), Color(0xFF17BECF)
)

private fun colorAt(idx: Int, override: String? = null): Color {
    if (!override.isNullOrBlank() && override.startsWith("#") && override.length == 7) {
        return try {
            Color(android.graphics.Color.parseColor(override))
        } catch (_: Throwable) {
            ChartPalette[idx % ChartPalette.size]
        }
    }
    return ChartPalette[idx % ChartPalette.size]
}

@Composable
internal fun BarChartNode(labels: List<String>, series: List<Triple<String, List<Double>, String?>>, title: String?) {
    val allValues = series.flatMap { it.second }
    val maxV = (allValues.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!title.isNullOrEmpty()) Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (labels.isEmpty() || series.isEmpty()) {
            Text("No data", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        val barColor = colorAt(0, series.firstOrNull()?.third)
        val groupWidth = 24.dp
        val groupGap = 8.dp
        val barCount = series.size
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(groupGap),
            verticalAlignment = Alignment.Bottom
        ) {
            labels.forEachIndexed { idx, lbl ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.Bottom,
                        modifier = Modifier.height(160.dp)
                    ) {
                        series.forEachIndexed { sIdx, s ->
                            val v = s.second.getOrNull(idx) ?: 0.0
                            val ratio = (v / maxV).coerceIn(0.0, 1.0).toFloat()
                            Box(
                                modifier = Modifier
                                    .width(groupWidth)
                                    .height((160 * ratio).dp.coerceAtLeast(2.dp))
                                    .background(colorAt(sIdx, s.third))
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        lbl,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        modifier = Modifier.width(groupWidth * barCount + (groupGap * (barCount - 1)))
                    )
                }
            }
        }
        // Legend
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            series.forEachIndexed { sIdx, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(colorAt(sIdx, s.third)))
                    Spacer(Modifier.width(4.dp))
                    Text(s.first, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
internal fun LineChartNode(labels: List<String>, series: List<Triple<String, List<Double>, String?>>, title: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!title.isNullOrEmpty()) Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (labels.isEmpty() || series.isEmpty()) {
            Text("No data", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        val allValues = series.flatMap { it.second }
        val maxV = (allValues.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        val minV = (allValues.minOrNull() ?: 0.0)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .background(MaterialTheme.colorScheme.surface)
        ) {
            val w = size.width
            val h = size.height
            val padX = 16f
            val padY = 16f
            val plotW = w - padX * 2
            val plotH = h - padY * 2
            val n = labels.size.coerceAtLeast(2)
            val stepX = plotW / (n - 1).coerceAtLeast(1)
            // grid
            for (i in 0..4) {
                val y = padY + plotH * i / 4
                drawLine(
                    color = Color(0x33888888),
                    start = Offset(padX, y),
                    end = Offset(w - padX, y),
                    strokeWidth = 1f
                )
            }
            // series
            series.forEachIndexed { sIdx, s ->
                val color = colorAt(sIdx, s.third)
                val path = Path()
                s.second.forEachIndexed { i, v ->
                    val x = padX + stepX * i
                    val ratio = ((v - minV) / (maxV - minV).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
                    val y = padY + plotH * (1f - ratio.toFloat())
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path = path, color = color, style = Stroke(width = 3f))
                // points
                s.second.forEachIndexed { i, v ->
                    val x = padX + stepX * i
                    val ratio = ((v - minV) / (maxV - minV).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
                    val y = padY + plotH * (1f - ratio.toFloat())
                    drawCircle(color = color, radius = 4f, center = Offset(x, y))
                }
            }
        }
        // x-axis labels
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            labels.forEach { Text(it, style = MaterialTheme.typography.labelSmall) }
        }
        // Legend
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            series.forEachIndexed { sIdx, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(colorAt(sIdx, s.third)))
                    Spacer(Modifier.width(4.dp))
                    Text(s.first, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
internal fun AreaChartNode(labels: List<String>, series: List<Triple<String, List<Double>, String?>>, title: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!title.isNullOrEmpty()) Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (labels.isEmpty() || series.isEmpty()) {
            Text("No data", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        val maxV = (series.flatMap { it.second }.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .background(MaterialTheme.colorScheme.surface)
        ) {
            val w = size.width
            val h = size.height
            val padX = 16f
            val padY = 16f
            val plotW = w - padX * 2
            val plotH = h - padY * 2
            val n = labels.size.coerceAtLeast(2)
            val stepX = plotW / (n - 1).coerceAtLeast(1)
            series.forEachIndexed { sIdx, s ->
                val color = colorAt(sIdx, s.third).copy(alpha = 0.4f)
                val path = Path()
                path.moveTo(padX, h - padY)
                s.second.forEachIndexed { i, v ->
                    val x = padX + stepX * i
                    val ratio = (v / maxV).coerceIn(0.0, 1.0).toFloat()
                    val y = padY + plotH * (1f - ratio)
                    path.lineTo(x, y)
                }
                path.lineTo(padX + stepX * (n - 1), h - padY)
                path.close()
                drawPath(path = path, color = color)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            series.forEachIndexed { sIdx, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(colorAt(sIdx, s.third)))
                    Spacer(Modifier.width(4.dp))
                    Text(s.first, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
internal fun PieChartNode(labels: List<String>, values: List<Double>, variant: String, title: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!title.isNullOrEmpty()) Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (labels.isEmpty() || values.isEmpty()) {
            Text("No data", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        val total = values.sum().coerceAtLeast(1e-9)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(modifier = Modifier.size(160.dp)) {
                var startAngle = -90f
                val ringWidth = if (variant == "donut") 36f else 0f
                values.forEachIndexed { i, v ->
                    val sweep = (v / total * 360.0).toFloat()
                    drawArc(
                        color = colorAt(i),
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = variant != "donut",
                        topLeft = Offset.Zero,
                        size = androidx.compose.ui.geometry.Size(size.width, size.height)
                    )
                    startAngle += sweep
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                labels.forEachIndexed { i, l ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(colorAt(i)))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "$l (${(values[i] / total * 100).toInt()}%)",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RadarChartNode(axes: List<String>, series: List<Triple<String, List<Double>, String?>>, title: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!title.isNullOrEmpty()) Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (axes.isEmpty() || series.isEmpty()) {
            Text("No data", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        val maxV = (series.flatMap { it.second }.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        Canvas(modifier = Modifier.size(220.dp)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = (size.minDimension / 2f) - 12f
            val n = axes.size
            for (ring in 1..4) {
                val path = Path()
                for (i in 0 until n) {
                    val theta = (Math.PI * 2 * i / n) - Math.PI / 2
                    val x = cx + r * ring / 4 * kotlin.math.cos(theta).toFloat()
                    val y = cy + r * ring / 4 * kotlin.math.sin(theta).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                drawPath(path = path, color = Color(0x33888888), style = Stroke(width = 1f))
            }
            series.forEachIndexed { sIdx, s ->
                val color = colorAt(sIdx, s.third)
                val path = Path()
                for (i in 0 until n) {
                    val theta = (Math.PI * 2 * i / n) - Math.PI / 2
                    val v = s.second.getOrNull(i) ?: 0.0
                    val ratio = (v / maxV).coerceIn(0.0, 1.0).toFloat()
                    val x = cx + r * ratio * kotlin.math.cos(theta).toFloat()
                    val y = cy + r * ratio * kotlin.math.sin(theta).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                drawPath(path = path, color = color.copy(alpha = 0.25f))
                drawPath(path = path, color = color, style = Stroke(width = 2f))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            series.forEachIndexed { sIdx, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(colorAt(sIdx, s.third)))
                    Spacer(Modifier.width(4.dp))
                    Text(s.first, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
internal fun HorizontalBarChartNode(labels: List<String>, series: List<Triple<String, List<Double>, String?>>, title: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!title.isNullOrEmpty()) Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (labels.isEmpty() || series.isEmpty()) {
            Text("No data", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        val maxV = (series.flatMap { it.second }.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        labels.forEachIndexed { i, l ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(l, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(80.dp))
                Spacer(Modifier.width(4.dp))
                Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    series.forEachIndexed { sIdx, s ->
                        val v = s.second.getOrNull(i) ?: 0.0
                        val ratio = (v / maxV).coerceIn(0.0, 1.0).toFloat()
                        Box(
                            modifier = Modifier
                                .weight(ratio.coerceAtLeast(0.001f).toFloat())
                                .height(16.dp)
                                .background(colorAt(sIdx, s.third))
                        )
                    }
                    if (series.isNotEmpty()) {
                        val totalRatio = (series.sumOf { it.second.getOrNull(i) ?: 0.0 } / maxV).coerceIn(0.0, 1.0).toFloat()
                        Box(modifier = Modifier.weight((1f - totalRatio).coerceAtLeast(0.001f)))
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            series.forEachIndexed { sIdx, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(colorAt(sIdx, s.third)))
                    Spacer(Modifier.width(4.dp))
                    Text(s.first, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
internal fun RadialChartNode(value: Double, max: Double, label: String?, variant: String) {
    val ratio = (value / max.coerceAtLeast(1e-9)).coerceIn(0.0, 1.0).toFloat()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(140.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawArc(
                    color = Color(0x33888888),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(8f, 8f),
                    size = androidx.compose.ui.geometry.Size(size.width - 16f, size.height - 16f),
                    style = Stroke(width = 16f)
                )
                drawArc(
                    color = colorAt(0),
                    startAngle = -90f,
                    sweepAngle = 360f * ratio,
                    useCenter = false,
                    topLeft = Offset(8f, 8f),
                    size = androidx.compose.ui.geometry.Size(size.width - 16f, size.height - 16f),
                    style = Stroke(width = 16f)
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${(ratio * 100).toInt()}%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (!label.isNullOrEmpty()) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun SingleStackedBarNode(segments: List<Map<String, Any?>>, label: String?) {
    val total = segments.sumOf { (it["value"] as? Number)?.toDouble() ?: 0.0 }.coerceAtLeast(1e-9)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!label.isNullOrEmpty()) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp)
                .clip(RoundedCornerShape(4.dp))
        ) {
            segments.forEachIndexed { i, seg ->
                val v = (seg["value"] as? Number)?.toDouble() ?: 0.0
                val color = (seg["color"] as? String)?.let { colorAt(0, it) } ?: colorAt(i)
                val w = (v / total).coerceIn(0.0, 1.0).toFloat()
                Box(
                    modifier = Modifier
                        .weight(w.coerceAtLeast(0.001f))
                        .fillMaxSize()
                        .background(color)
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            segments.forEachIndexed { i, seg ->
                val name = (seg["label"] as? String) ?: "Segment $i"
                val color = (seg["color"] as? String)?.let { colorAt(0, it) } ?: colorAt(i)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(color))
                    Spacer(Modifier.width(4.dp))
                    Text(name, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
internal fun ScatterChartNode(
    series: List<Pair<String, List<Triple<Double, Double, String?>>>>,
    xLabel: String?,
    yLabel: String?,
    title: String?
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!title.isNullOrEmpty()) Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (series.isEmpty()) {
            Text("No data", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        val all = series.flatMap { it.second }
        val minX = (all.minOfOrNull { it.first } ?: 0.0)
        val maxX = (all.maxOfOrNull { it.first } ?: 1.0).coerceAtLeast(minX + 1e-9)
        val minY = (all.minOfOrNull { it.second } ?: 0.0)
        val maxY = (all.maxOfOrNull { it.second } ?: 1.0).coerceAtLeast(minY + 1e-9)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .background(MaterialTheme.colorScheme.surface)
        ) {
            val w = size.width
            val h = size.height
            val padX = 24f
            val padY = 16f
            val plotW = w - padX * 2
            val plotH = h - padY * 2
            // grid
            for (i in 0..4) {
                val x = padX + plotW * i / 4
                val y = padY + plotH * i / 4
                drawLine(Color(0x33888888), Offset(x, padY), Offset(x, h - padY), strokeWidth = 1f)
                drawLine(Color(0x33888888), Offset(padX, y), Offset(w - padX, y), strokeWidth = 1f)
            }
            series.forEachIndexed { sIdx, s ->
                val color = colorAt(sIdx)
                s.second.forEach { p ->
                    val rx = ((p.first - minX) / (maxX - minX)).coerceIn(0.0, 1.0).toFloat()
                    val ry = ((p.second - minY) / (maxY - minY)).coerceIn(0.0, 1.0).toFloat()
                    val x = padX + plotW * rx
                    val y = padY + plotH * (1f - ry)
                    drawCircle(color = color, radius = 5f, center = Offset(x, y))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            series.forEachIndexed { sIdx, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(colorAt(sIdx)))
                    Spacer(Modifier.width(4.dp))
                    Text(s.first, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Form nodes
// ═══════════════════════════════════════════════════════════════════════════

@Composable
internal fun FormContainer(
    name: String,
    buttons: Map<*, *>?,
    controls: List<*>,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        controls.forEach { ctrl ->
            RenderAny(ctrl, ctx, onAction)
        }
        if (buttons != null) {
            // Buttons is a Map<*,*> wrapped value: {name:"Buttons", args:[...]}
            RenderAny(buttons, ctx, onAction)
        }
    }
}

@Composable
internal fun FormControlNode(label: String, field: Any?, ctx: EvalContext, onAction: (ActionEvent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (label.isNotEmpty()) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        RenderAny(field, ctx, onAction)
    }
}

@Composable
internal fun InputNode(
    name: String,
    placeholder: String,
    type: String,
    validation: Any?,
    binding: String?,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val initial = binding?.let { ctx.state[it]?.toString() } ?: ""
    var text by remember(binding, initial) { mutableStateOf(initial) }
    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v
            binding?.let { ctx.setVar(it, v) }
        },
        placeholder = { Text(placeholder) },
        singleLine = type != "text" || true,
        textStyle = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
internal fun TextAreaNode(
    name: String,
    placeholder: String,
    rows: Int,
    binding: String?,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val initial = binding?.let { ctx.state[it]?.toString() } ?: ""
    var text by remember(binding, initial) { mutableStateOf(initial) }
    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v
            binding?.let { ctx.setVar(it, v) }
        },
        placeholder = { Text(placeholder) },
        textStyle = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
        minLines = rows,
        modifier = Modifier.fillMaxWidth().heightIn(min = (rows * 22).dp)
    )
}

@Composable
internal fun SelectNode(
    name: String,
    items: List<Pair<String, String>>,
    validation: Any?,
    binding: String?,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val current = binding?.let { ctx.state[it]?.toString() } ?: items.firstOrNull()?.first ?: ""
    var expanded by remember { mutableStateOf(false) }
    val currentLabel = items.firstOrNull { it.first == current }?.second ?: current.ifEmpty { "Select..." }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(currentLabel)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            items.forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        binding?.let { ctx.setVar(it, value) }
                        expanded = false
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DatePickerNode(
    name: String,
    label: String,
    binding: String?,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val current = binding?.let { (ctx.state[it] as? Number)?.toLong() } ?: 0L
    var showDialog by remember { mutableStateOf(false) }
    val display = if (current > 0L) {
        try {
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(java.util.Date(current))
        } catch (_: Throwable) { "" }
    } else ""
    OutlinedButton(onClick = { showDialog = true }, modifier = Modifier.fillMaxWidth()) {
        Text(if (display.isNotEmpty()) "$label: $display" else "Pick $label")
    }
    if (showDialog) {
        val state = rememberDatePickerState(initialSelectedDateMillis = current.takeIf { it > 0L })
        DatePickerDialog(
            onDismissRequest = { showDialog = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        binding?.let { ctx.setVar(it, ms) }
                    }
                    showDialog = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = state)
        }
    }
}

@Composable
internal fun SliderNode(
    name: String,
    label: String,
    min: Float,
    max: Float,
    step: Float,
    binding: String?,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val initial = binding?.let { (ctx.state[it] as? Number)?.toFloat() } ?: min
    var value by remember(binding, initial) { mutableStateOf(initial.coerceIn(min, max)) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "$label: ${if (value == value.toInt().toFloat()) value.toInt().toString() else "%.2f".format(value)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = value,
            onValueChange = { v ->
                val snapped = if (step > 0f) Math.round((v - min) / step) * step + min else v
                value = snapped.coerceIn(min, max)
                binding?.let { ctx.setVar(it, value) }
            },
            valueRange = min..max
        )
    }
}

@Composable
internal fun CheckBoxGroupNode(
    name: String,
    label: String,
    items: List<Pair<String, String>>,
    binding: String?,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val initial: List<String> = (binding?.let { ctx.state[it] } as? List<*>)
        ?.mapNotNull { it?.toString() }
        ?: emptyList()
    val selected = remember(binding) { androidx.compose.runtime.mutableStateListOf<String>().also { it.addAll(initial) } }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (label.isNotEmpty()) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items.forEach { (value, lbl) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = value in selected,
                    onCheckedChange = { checked ->
                        if (checked) {
                            if (value !in selected) selected.add(value)
                        } else {
                            selected.remove(value)
                        }
                        binding?.let { ctx.setVar(it, selected.toList()) }
                    }
                )
                Text(lbl, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun RadioGroupNode(
    name: String,
    label: String,
    items: List<Pair<String, String>>,
    binding: String?,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val current = binding?.let { ctx.state[it]?.toString() } ?: items.firstOrNull()?.first ?: ""
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (label.isNotEmpty()) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items.forEach { (value, lbl) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = current == value,
                    onClick = {
                        binding?.let { ctx.setVar(it, value) }
                    }
                )
                Text(lbl, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun SwitchGroupNode(
    name: String,
    label: String,
    items: List<Pair<String, String>>,
    binding: String?,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val initialMap: Map<String, Boolean> = (binding?.let { ctx.state[it] } as? Map<*, *>)
        ?.mapNotNull { (k, v) -> k?.toString()?.let { it to (v == true) } }
        ?.toMap()
        ?: emptyMap()
    val map = remember(binding) {
        androidx.compose.runtime.mutableStateMapOf<String, Boolean>().also { it.putAll(initialMap) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (label.isNotEmpty()) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items.forEach { (value, lbl) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = map[value] == true,
                    onCheckedChange = { v ->
                        map[value] = v
                        binding?.let { ctx.setVar(it, map.toMap()) }
                    }
                )
                Text(lbl, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Interactive nodes
// ═══════════════════════════════════════════════════════════════════════════

@Composable
internal fun ButtonNode(
    label: String,
    actionExpr: Expr.Action?,
    variant: String,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val scope = rememberCoroutineScope()
    val onClick: () -> Unit = {
        if (actionExpr != null) {
            scope.launch {
                val events = ctx.runAction(actionExpr.steps)
                events.forEach { onAction(it) }
            }
        } else {
            onAction(ActionEvent(
                type = BuiltinActionType.BUTTON_CLICK,
                params = mapOf("label" to label),
                humanFriendlyMessage = label
            ))
        }
    }
    when (variant) {
        "secondary" -> OutlinedButton(onClick = onClick) { Text(label) }
        "text" -> TextButton(onClick = onClick) { Text(label) }
        "danger" -> Button(
            onClick = onClick,
            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error
            )
        ) { Text(label) }
        else -> Button(onClick = onClick) { Text(label) }
    }
}

@Composable
internal fun ButtonsContainer(
    buttons: List<*>,
    align: Arrangement.Horizontal,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (buttons.size > 1) Arrangement.spacedBy(8.dp) else align,
        verticalAlignment = Alignment.CenterVertically
    ) {
        buttons.forEach { btn -> RenderAny(btn, ctx, onAction) }
    }
}

@Composable
internal fun CarouselNode(
    children: List<*>,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(), // native: touch-action pan-x — horizontal only, no vertical hijack
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 4.dp)
    ) {
        items(children.size) { i -> RenderAny(children[i], ctx, onAction) }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Tabs / Accordion / Steps / Modal
// ═══════════════════════════════════════════════════════════════════════════

@Composable
internal fun TabsContainer(
    tabs: List<*>,
    default: String?,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val items = tabs.mapNotNull { parseTabItem(it) }
    if (items.isEmpty()) return
    var current by remember { mutableStateOf(default ?: items.first().first) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items.forEach { (id, label, _) ->
                val selected = current == id
                if (selected) {
                    Button(onClick = { current = id }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(label)
                    }
                } else {
                    OutlinedButton(onClick = { current = id }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(label)
                    }
                }
            }
        }
        val active = items.firstOrNull { it.first == current }
        if (active != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                active.third.forEach { RenderAny(it, ctx, onAction) }
            }
        }
    }
}

private fun parseTabItem(node: Any?): Triple<String, String, List<*>>? {
    if (node !is Map<*, *>) return null
    val args = node["args"] as? List<*>
    val id = (args?.getOrNull(0) ?: node["value"])?.toString() ?: return null
    val label = (args?.getOrNull(1) ?: node["trigger"])?.toString() ?: id
    val content = (args?.getOrNull(2) ?: node["content"]) as? List<*> ?: emptyList<Any?>()
    return Triple(id, label, content)
}

@Composable
internal fun AccordionContainer(
    items: List<*>,
    allowMultiple: Boolean,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val parsed = items.mapNotNull { parseAccordionItem(it) }
    var openSet by remember { mutableStateOf(setOf<String>()) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        parsed.forEach { (title, content) ->
            val isOpen = title in openSet
            Surface(
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = androidx.compose.material.ripple.rememberRipple(bounded = true),
                                role = Role.Button,
                                onClick = {
                                    openSet = if (allowMultiple) {
                                        if (isOpen) openSet - title else openSet + title
                                    } else {
                                        if (isOpen) emptySet() else setOf(title)
                                    }
                                }
                            )
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Icon(
                            if (isOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null
                        )
                    }
                    if (isOpen) {
                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            content.forEach { RenderAny(it, ctx, onAction) }
                        }
                    }
                }
            }
        }
    }
}

private fun parseAccordionItem(node: Any?): Pair<String, List<*>>? {
    if (node !is Map<*, *>) return null
    val args = node["args"] as? List<*>
    val title = (args?.getOrNull(0) ?: node["title"])?.toString() ?: return null
    val content = (args?.getOrNull(1) ?: node["content"]) as? List<*> ?: emptyList<Any?>()
    return title to content
}

@Composable
internal fun StepsContainer(
    items: List<*>,
    current: Int,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val parsed = items.mapNotNull { parseStepItem(it) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        parsed.forEachIndexed { i, (label, content) ->
            val isCurrent = i == current
            val isDone = i < current
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(
                            if (isCurrent) MaterialTheme.colorScheme.primary
                            else if (isDone) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surfaceVariant
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isDone) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Text(
                            "${i + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isCurrent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal)
                    if (isCurrent) {
                        content.forEach { RenderAny(it, ctx, onAction) }
                    }
                }
            }
        }
    }
}

private fun parseStepItem(node: Any?): Pair<String, List<*>>? {
    if (node !is Map<*, *>) return null
    val args = node["args"] as? List<*>
    val label = (args?.getOrNull(0) ?: node["label"])?.toString() ?: return null
    val content = (args?.getOrNull(1) ?: node["content"]) as? List<*> ?: emptyList<Any?>()
    return label to content
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModalNode(
    title: String,
    openRef: String,
    content: List<*>,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val open = ctx.state[openRef] == true
    if (!open) return
    AlertDialog(
        onDismissRequest = { ctx.setVar(openRef, false) },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                content.forEach { RenderAny(it, ctx, onAction) }
            }
        },
        confirmButton = {
            TextButton(onClick = { ctx.setVar(openRef, false) }) { Text("Close") }
        }
    )
}

// ═══════════════════════════════════════════════════════════════════════════
// Heading & link nodes (OpenClaw-OS parity)
// ═══════════════════════════════════════════════════════════════════════════

@Composable
internal fun HeadingNode(text: String, level: String, subtitle: String?) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        val style = when (level) {
            "h1" -> MaterialTheme.typography.headlineLarge
            "h3" -> MaterialTheme.typography.titleLarge
            else -> MaterialTheme.typography.headlineMedium
        }
        Text(text = text, style = style, fontWeight = FontWeight.Bold)
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
internal fun LinkNode(label: String, url: String, onAction: (ActionEvent) -> Unit) {
    Text(
        text = label,
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.bodyMedium.copy(
            textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
        ),
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = androidx.compose.material.ripple.rememberRipple(bounded = false),
            role = Role.Button,
            onClick = {
                onAction(ActionEvent(
                    type = BuiltinActionType.OPEN_URL,
                    params = mapOf("url" to url),
                    humanFriendlyMessage = url
                ))
            }
        )
    )
}

@Composable
internal fun DividerNode() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = 8.dp),
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

@Composable
internal fun HeroNode(
    title: String,
    subtitle: String?,
    cta: String?,
    action: Expr.Action?,
    ctx: EvalContext,
    onAction: (ActionEvent) -> Unit
) {
    val scope = rememberCoroutineScope()
    val onCtaClick: () -> Unit = {
        if (action != null) {
            scope.launch {
                val events = ctx.runAction(action.steps)
                events.forEach { onAction(it) }
            }
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                )
            }
            if (!cta.isNullOrBlank() && action != null) {
                Button(onClick = onCtaClick) {
                    Text(cta)
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Data display nodes (KPI tiles, lists)
// ═══════════════════════════════════════════════════════════════════════════

@Composable
internal fun StatCardNode(label: String, value: Any?, variant: String, delta: String?) {
    val color = when (variant) {
        "success" -> MaterialTheme.colorScheme.tertiary
        "danger" -> MaterialTheme.colorScheme.error
        "warning" -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringify(value),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = color
            )
            if (!delta.isNullOrBlank()) {
                Text(
                    text = delta,
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        delta.startsWith("+") -> MaterialTheme.colorScheme.tertiary
                        delta.startsWith("-") -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@Composable
internal fun MetricNode(label: String, value: Any?) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = stringify(value),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
internal fun KpiCardNode(label: String, value: Any?, subtitle: String?, trend: String) {
    val trendIcon = when (trend) {
        "up" -> "↑"
        "down" -> "↓"
        else -> "→"
    }
    val trendColor = when (trend) {
        "up" -> MaterialTheme.colorScheme.tertiary
        "down" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = trendIcon,
                    style = MaterialTheme.typography.titleMedium,
                    color = trendColor
                )
            }
            Text(
                text = stringify(value),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun ListNode(items: List<*>, ctx: EvalContext, onAction: (ActionEvent) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        items.forEach { item ->
            // Inline list item: (label, value, hint?)
            when (item) {
                is Map<*, *> -> {
                    @Suppress("UNCHECKED_CAST")
                    val args = (item["args"] as? List<Any?>) ?: emptyList()
                    val label = (args.getOrNull(0) as? String) ?: ""
                    val value = args.getOrNull(1)
                    val hint = args.getOrNull(2)?.toString()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            if (!hint.isNullOrBlank()) {
                                Text(
                                    hint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            stringify(value),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                else -> Text(stringify(item), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Loading & status nodes
// ═══════════════════════════════════════════════════════════════════════════

@Composable
internal fun SpinnerNode(size: String) {
    val dp = when (size) {
        "small" -> 16.dp
        "large" -> 48.dp
        else -> 24.dp
    }
    Box(modifier = Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            modifier = Modifier.size(dp),
            strokeWidth = (dp.value / 8f).dp
        )
    }
}

@Composable
internal fun SkeletonNode(count: Int, height: Int) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        repeat(count) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
        }
    }
}

@Composable
internal fun TableSkeletonNode(rows: Int, cols: Int) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Header skeleton row
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(cols) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(20.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        // Body skeleton rows
        repeat(rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(cols) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(16.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    )
                }
            }
        }
    }
}

@Composable
internal fun ProgressNode(value: Double, max: Double, label: String?) {
    val pct = if (max > 0) (value / max).coerceIn(0.0, 1.0).toFloat() else 0f
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        if (!label.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(label, style = MaterialTheme.typography.bodySmall)
                Text(
                    "${(pct * 100).toInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
        LinearProgressIndicator(
            progress = { pct },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Toast notification (auto-dismissing, inline)
// ═══════════════════════════════════════════════════════════════════════════

@Composable
internal fun ToastNode(message: String, variant: String) {
    val color = when (variant) {
        "success" -> MaterialTheme.colorScheme.tertiaryContainer
        "warning" -> MaterialTheme.colorScheme.secondaryContainer
        "error" -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val onColor = when (variant) {
        "success" -> MaterialTheme.colorScheme.onTertiaryContainer
        "warning" -> MaterialTheme.colorScheme.onSecondaryContainer
        "error" -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(8.dp),
        color = color,
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = onColor,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Helpers used by the renderer
// ═══════════════════════════════════════════════════════════════════════════

@Composable
fun RenderAny(node: Any?, ctx: EvalContext, onAction: (ActionEvent) -> Unit) {
    when (node) {
        null -> Unit
        is Map<*, *> -> {
            val name = node["name"]?.toString()
            @Suppress("UNCHECKED_CAST")
            val args = (node["args"] as? List<Any?>) ?: emptyList()
            if (name != null) {
                val def = (ctx as? GenUiContext)?.library?.components?.get(name)
                if (def != null) def.render(args, ctx, onAction)
                else Text("[unknown: $name]", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else {
                Text("[invalid inline: $node]", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        is List<*> -> node.forEach { RenderAny(it, ctx, onAction) }
        is String -> Text(node, style = MaterialTheme.typography.bodyMedium)
        else -> Text(stringify(node), style = MaterialTheme.typography.bodyMedium)
    }
}

internal fun stringify(v: Any?): String = when (v) {
    null -> ""
    is String -> v
    is Number, is Boolean -> v.toString()
    is List<*> -> v.joinToString(", ") { stringify(it) }
    is Map<*, *> -> v.entries.joinToString(", ") { "${it.key}: ${stringify(it.value)}" }
    else -> v.toString()
}

private fun parseAspectRatio(s: String): Float? {
    val parts = s.split(":")
    if (parts.size != 2) return null
    val w = parts[0].toFloatOrNull() ?: return null
    val h = parts[1].toFloatOrNull() ?: return null
    if (h <= 0f) return null
    return w / h
}
