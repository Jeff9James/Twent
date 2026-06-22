package com.ai.assistance.operit.ui.features.agents.genui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.ui.features.agents.genui.GenUiLangParser.ActionStep
import com.ai.assistance.operit.ui.features.agents.genui.GenUiLangParser.Expr
import com.ai.assistance.operit.ui.features.agents.genui.GenUiLangParser.Stmt
import kotlinx.coroutines.launch

// ═══════════════════════════════════════════════════════════════════════════
// Component registry (the OpenUI "library")
// ═══════════════════════════════════════════════════════════════════════════

/**
 * Grouping of components in the generated system prompt. Mirrors
 * `componentGroups` from `openui-docs/openui-lang/defining-components.mdx`.
 * The LLM uses these to find the right component faster.
 */
data class ComponentGroup(
    val name: String,
    val components: List<String>,
    val notes: List<String> = emptyList()
)

/**
 * Evaluation context passed to every component renderer. Components read
 * reactive state from `state[name]`, mutate it via [setVar], and trigger
 * tool re-fetches via [runQuery] / [runMutation].
 *
 * Two-way binding pattern (mirrors `useStateField` from
 * `openui-docs/openui-lang/interactivity.mdx`):
 *   val current = ctx.state[name] as? String
 *   ctx.setVar(name, "v")  // On user input
 */
abstract class EvalContext {
    abstract val state: Map<String, Any?>
    abstract val data: Map<String, Any?>

    /** Mutate a `$variable`. The underlying map is a SnapshotStateMap. */
    abstract fun setVar(name: String, value: Any?)

    /** Re-execute a top-level `Query(id, ...)` with its current args. */
    abstract suspend fun runQuery(id: String): ToolResult

    /** Execute a top-level `Mutation(id, ...)`. Triggered by `@Run`. */
    abstract suspend fun runMutation(id: String): ToolResult

    /** Run all action steps in an `Action([...])` expression. */
    abstract suspend fun runAction(steps: List<ActionStep>): List<ActionEvent>

    /** Current form-level state, if any. */
    open fun formState(): Map<String, Any?> = emptyMap()

    /** Name of the current form scope, if any. */
    open fun currentForm(): String? = null
}

data class ComponentDef(
    val name: String,
    val description: String,
    val argNames: List<String>,
    val argDescriptions: List<String>,
    val group: String? = null,
    val render: @Composable (args: List<Any?>, ctx: EvalContext, onAction: (ActionEvent) -> Unit) -> Unit
)

/**
 * The full OpenUI component library — assembled once, used by every renderer.
 * `openuiChatLibrary`-style: static (no Query/Mutation/$state) by default,
 * but when the host provides a [ToolProvider] to the renderer, Queries and
 * Mutations activate.
 */
class GenUiLibrary {

    val components: Map<String, ComponentDef>

    /**
     * Group definitions for prompt generation. Order in this list is the
     * order in the prompt. Components not in any group are listed under
     * "Ungrouped" at the end.
     */
    val componentGroups: List<ComponentGroup> = listOf(
        ComponentGroup(
            name = "Layout",
            components = listOf(
                "Card", "CardHeader", "Stack", "Row",
                "SectionBlock", "SectionItem", "Tabs", "TabItem",
                "Accordion", "AccordionItem", "Steps", "StepsItem", "Modal",
                "Divider", "Hero"
            ),
            notes = listOf(
                "- Every GenUI response must wrap its content in a Card.",
                "- Stack: (children, direction, gap, align, justify, wrap).",
                "  direction: 'row' | 'col' (default 'col').",
                "  gap: 's' (4dp) | 'm' (8dp) | 'l' (16dp) | 'xl' (24dp). Default 'm'.",
                "  align (cross-axis): 'start' | 'center' | 'end' | 'stretch'. Default 'start'.",
                "  justify (main-axis): 'start' | 'center' | 'end' | 'space-between' | 'space-around'. Default 'start'.",
                "  wrap: true | false. Default false.",
                "- Card variant: 'card' (raised) | 'sunk' (flat) | 'clear' (no border).",
                "- Modal(title, ${'$'}openBinding, children) — two-way binds to a ${'$'}bool.",
                "- Tabs requires a list of TabItem('id', 'Label', [content]).",
                "- Hero(title, subtitle, cta, action) — large banner with optional CTA.",
                "- Divider — horizontal rule separator."
            )
        ),
        ComponentGroup(
            name = "Content",
            components = listOf(
                "Text", "TextContent", "MarkDownRenderer", "Callout", "TextCallout",
                "Image", "ImageBlock", "ImageGallery", "CodeBlock", "Separator",
                "StatusBadge", "Tag", "TagBlock", "ListBlock", "ListItem",
                "FollowUpBlock", "FollowUpItem", "Heading", "Link", "Toast"
            ),
            notes = listOf(
                "- Text size: 'h1' | 'h2' | 'h3' | 'body' | 'caption'.",
                "- TextContent variants (OpenUI v0.5+): 'small' | 'body' | 'large' | 'large-heavy' | 'sunk' | 'info' | 'success' | 'warning' | 'danger'.",
                "- StatusBadge level: 'success' | 'warning' | 'error' | 'info'.",
                "- Callout type: 'info' | 'success' | 'warning' | 'error'. Use for inline messaging.",
                "- Tag + TagBlock for keyword chips.",
                "- FollowUpBlock: list of suggested follow-up strings. Tap sends a continue_conversation action with the suggestion text.",
                "- Heading is semantic: h1/h2/h3 with optional subtitle (prefer over TextContent for section headers).",
                "- Link(label, url) renders a clickable link that opens via @OpenUrl.",
                "- Toast renders inline (auto-dismisses visually)."
            )
        ),
        ComponentGroup(
            name = "Data",
            components = listOf(
                "Table", "Col", "StatCard", "Metric", "KpiCard", "List", "ListItem",
                "BarChart", "LineChart", "AreaChart", "PieChart",
                "RadarChart", "HorizontalBarChart", "RadialChart",
                "SingleStackedBarChart", "ScatterChart", "ScatterSeries", "Point",
                "Series"
            ),
            notes = listOf(
                "- Table expects Col('Header', 'field') objects and an array of row objects.",
                "- Charts accept labels + series. data.rows.title — array pluck: extracts `title` from every row.",
                "- Series('Label', values, color?). Use for multi-series line/bar/area charts.",
                "- ScatterChart requires ScatterSeries (collection of Point(x, y)).",
                "- StatCard / KpiCard / Metric — KPI tiles. StatCard is the most common; KpiCard adds a subtitle; Metric is the most compact.",
                "- List(items) — vertical list of ListItem(label, value, hint?)."
            )
        ),
        ComponentGroup(
            name = "Forms",
            components = listOf(
                "Form", "FormControl", "Input", "TextArea", "Select", "SelectItem",
                "DatePicker", "Slider", "CheckBoxGroup", "RadioGroup", "SwitchGroup"
            ),
            notes = listOf(
                "- Form(name, Buttons(...), controls) — top-level form container.",
                "- FormControl(label, field) — wraps a single Input/TextArea/Select/etc.",
                "- Two-way binding: pass ${'$'}stateVar (no quotes) as the value/binding arg.",
                "- Buttons takes a list of Button instances.",
                "- Select uses SelectItem('value', 'Label').",
                "- DatePicker(fieldName, label) — opens a Material 3 date picker on tap.",
                "- Slider(fieldName, label, min, max, step, ${'$'}binding)."
            )
        ),
        ComponentGroup(
            name = "Interactive",
            components = listOf("Button", "Buttons", "Carousel"),
            notes = listOf(
                "- Button / Buttons: action parameter is an Action([...]) expression.",
                "  Action([@Set(${'$'}x, v), @Run(q), @ToAssistant('msg'), @OpenUrl('url'),",
                "          @CopyToClipboard('text'), @ShowToast('msg'), @Navigate('route')]).",
                "- Carousel(children) — horizontally-scrolling card list."
            )
        ),
        ComponentGroup(
            name = "Loading",
            components = listOf("Spinner", "Skeleton", "TableSkeleton"),
            notes = listOf(
                "- Spinner(size) — animated loading indicator (size: 'small' | 'medium' | 'large').",
                "- Skeleton(count, height) — placeholder rows while data loads.",
                "- TableSkeleton(rows, columns) — placeholder for a Table while data is fetching."
            )
        ),
        ComponentGroup(
            name = "Status",
            components = listOf("Progress"),
            notes = listOf(
                "- Progress(value, max, label?) — progress bar (0..max, default max=100)."
            )
        )
    )

    val rootName: String = "Card"

    init {
        components = buildList {
            // ─── Layout ──────────────────────────────────────────────────
            add(ComponentDef(
                name = "Card",
                group = "Layout",
                description = "Top-level container. Every GenUI response wraps its content in a Card. Supports 'card' (raised), 'sunk' (flat), 'clear' (no border) variants.",
                argNames = listOf("children", "variant", "direction", "gap", "align", "justify"),
                argDescriptions = listOf(
                    "Children components",
                    "'card' | 'sunk' | 'clear' (default 'card')",
                    "'row' | 'col' (default 'col')",
                    "'s' | 'm' | 'l' | 'xl' (default 'm')",
                    "Cross-axis: 'start' | 'center' | 'end' | 'stretch'",
                    "Main-axis: 'start' | 'center' | 'end' | 'space-between' | 'space-around'"
                )
            ) { args, ctx, onAction ->
                val children = (args.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                val variant = (args.getOrNull(1) as? String) ?: "card"
                val direction = (args.getOrNull(2) as? String) ?: "col"
                val gap = gapDp(args.getOrNull(3) as? String)
                val align = parseAlign(args.getOrNull(4) as? String)
                val justify = parseJustify(args.getOrNull(5) as? String)
                CardContainer(children, ctx, onAction, variant, direction, gap, align, justify)
            })

            add(ComponentDef(
                name = "CardHeader",
                group = "Layout",
                description = "Titled header for a Card. Use for section titles at the top of a card.",
                argNames = listOf("title", "subtitle"),
                argDescriptions = listOf("Header text", "Optional secondary line")
            ) { args, ctx, _ ->
                val title = (args.getOrNull(0) as? String) ?: ""
                val subtitle = (args.getOrNull(1) as? String)
                CardHeaderNode(title, subtitle)
            })

            add(ComponentDef(
                name = "Stack",
                group = "Layout",
                description = "Vertical/horizontal flex container with full flex params. direction 'row' or 'col', gap, align, justify, wrap.",
                argNames = listOf("children", "direction", "gap", "align", "justify", "wrap"),
                argDescriptions = listOf(
                    "Children",
                    "'row' | 'col' (default 'col')",
                    "'s' | 'm' | 'l' | 'xl' (default 'm')",
                    "'start' | 'center' | 'end' | 'stretch' (default 'start')",
                    "'start' | 'center' | 'end' | 'space-between' | 'space-around' (default 'start')",
                    "true | false (default false)"
                )
            ) { args, ctx, onAction ->
                val children = (args.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                val direction = (args.getOrNull(1) as? String) ?: "col"
                val gap = gapDp(args.getOrNull(2) as? String)
                val align = parseAlign(args.getOrNull(3) as? String)
                val justify = parseJustify(args.getOrNull(4) as? String)
                val wrap = args.getOrNull(5) == true
                StackContainer(children, ctx, onAction, direction, gap, align, justify, wrap)
            })

            add(ComponentDef(
                name = "Row",
                group = "Layout",
                description = "Shorthand for horizontal Stack with default gap.",
                argNames = listOf("children", "gap"),
                argDescriptions = listOf("Children", "Gap token (default 'm')")
            ) { args, ctx, onAction ->
                val children = (args.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                val gap = gapDp(args.getOrNull(1) as? String)
                StackContainer(children, ctx, onAction, "row", gap, Alignment.Top, Arrangement.Start, false)
            })

            add(ComponentDef(
                name = "SectionBlock",
                group = "Layout",
                description = "Titled section with subtle card background.",
                argNames = listOf("title", "children"),
                argDescriptions = listOf("Section title", "Children components")
            ) { args, ctx, onAction ->
                val title = (args.getOrNull(0) as? String) ?: ""
                val children = (args.getOrNull(1) as? List<*>) ?: emptyList<Any?>()
                SectionBlock(title, children, ctx, onAction)
            })

            add(ComponentDef(
                name = "SectionItem",
                group = "Layout",
                description = "Row inside a SectionBlock: label + value (or children).",
                argNames = listOf("label", "value", "children"),
                argDescriptions = listOf("Label", "Value (string/number)", "Optional children")
            ) { args, ctx, onAction ->
                val label = (args.getOrNull(0) as? String) ?: ""
                val value = args.getOrNull(1)
                val children = (args.getOrNull(2) as? List<*>) ?: emptyList<Any?>()
                SectionItemNode(label, value, children, ctx, onAction)
            })

            add(ComponentDef(
                name = "Tabs",
                group = "Layout",
                description = "Tabbed layout. Pass a list of TabItem('id', 'Label', [content]).",
                argNames = listOf("tabs", "default"),
                argDescriptions = listOf("List of TabItem", "Default tab id (optional)")
            ) { args, ctx, onAction ->
                val tabs = (args.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                val default = (args.getOrNull(1) as? String)
                TabsContainer(tabs, default, ctx, onAction)
            })

            add(ComponentDef(
                name = "TabItem",
                group = "Layout",
                description = "Single tab: (id, label, [content]).",
                argNames = listOf("id", "label", "content"),
                argDescriptions = listOf("Tab id", "Tab label", "Content components")
            ) { _, _, _ -> /* rendered via Tabs */ })

            add(ComponentDef(
                name = "Accordion",
                group = "Layout",
                description = "Expandable/collapsible list of items. Each item is an AccordionItem(title, [content]).",
                argNames = listOf("items", "allowMultiple"),
                argDescriptions = listOf("List of AccordionItem", "Allow multiple open (default false)")
            ) { args, ctx, onAction ->
                val items = (args.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                val allowMultiple = args.getOrNull(1) == true
                AccordionContainer(items, allowMultiple, ctx, onAction)
            })

            add(ComponentDef(
                name = "AccordionItem",
                group = "Layout",
                description = "Single accordion item: (title, [content]).",
                argNames = listOf("title", "content"),
                argDescriptions = listOf("Title", "Content components")
            ) { _, _, _ -> /* rendered via Accordion */ })

            add(ComponentDef(
                name = "Steps",
                group = "Layout",
                description = "Numbered stepper. Items are StepsItem(label, [content]).",
                argNames = listOf("items", "current"),
                argDescriptions = listOf("List of StepsItem", "Current step index (0-based)")
            ) { args, ctx, onAction ->
                val items = (args.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                val current = (args.getOrNull(1) as? Number)?.toInt() ?: 0
                StepsContainer(items, current, ctx, onAction)
            })

            add(ComponentDef(
                name = "StepsItem",
                group = "Layout",
                description = "Single step: (label, [content]).",
                argNames = listOf("label", "content"),
                argDescriptions = listOf("Step label", "Optional content")
            ) { _, _, _ -> /* rendered via Steps */ })

            add(ComponentDef(
                name = "Modal",
                group = "Layout",
                description = "Modal dialog two-way bound to a ${'$'}bool state. Modal(title, ${'$'}openBinding, [content]).",
                argNames = listOf("title", "open", "content"),
                argDescriptions = listOf("Modal title", "${'$'}state name (bool) controlling visibility", "Content components")
            ) { args, ctx, onAction ->
                val title = (args.getOrNull(0) as? String) ?: ""
                val openRef = (args.getOrNull(1) as? String)?.removePrefix("$") ?: ""
                val content = (args.getOrNull(2) as? List<*>) ?: emptyList<Any?>()
                ModalNode(title, openRef, content, ctx, onAction)
            })

            // ─── Content ──────────────────────────────────────────────────
            add(ComponentDef(
                name = "Text",
                group = "Content",
                description = "Static text with size, weight, muted, and align props.",
                argNames = listOf("value", "size", "weight", "muted", "align"),
                argDescriptions = listOf(
                    "Text content",
                    "'h1' | 'h2' | 'h3' | 'body' | 'caption'",
                    "'bold' | 'normal'",
                    "true for de-emphasized",
                    "'start' | 'center' | 'end'"
                )
            ) { args, _, _ ->
                val value = (args.getOrNull(0) as? String) ?: ""
                val size = (args.getOrNull(1) as? String) ?: "body"
                val weight = (args.getOrNull(2) as? String) ?: "normal"
                val muted = args.getOrNull(3) == true
                val align = parseTextAlign(args.getOrNull(4) as? String)
                val style = when (size) {
                    "h1" -> MaterialTheme.typography.headlineMedium
                    "h2" -> MaterialTheme.typography.headlineSmall
                    "h3" -> MaterialTheme.typography.titleLarge
                    "caption" -> MaterialTheme.typography.bodySmall
                    else -> MaterialTheme.typography.bodyMedium
                }
                Text(
                    text = value,
                    style = style,
                    fontWeight = if (weight == "bold") FontWeight.Bold else FontWeight.Normal,
                    color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    textAlign = align
                )
            })

            add(ComponentDef(
                name = "TextContent",
                group = "Content",
                description = "Dynamic text with size variant — small | body | large | large-heavy | sunk | info | success | warning | danger.",
                argNames = listOf("value", "variant"),
                argDescriptions = listOf("Value to display", "Variant token (default 'body')")
            ) { args, _, _ ->
                val raw = args.getOrNull(0)
                val variant = (args.getOrNull(1) as? String) ?: "body"
                TextContentNode(raw, variant)
            })

            add(ComponentDef(
                name = "MarkDownRenderer",
                group = "Content",
                description = "Renders a markdown string. Supports headers, lists, code, links.",
                argNames = listOf("value"),
                argDescriptions = listOf("Markdown source")
            ) { args, _, _ ->
                val md = (args.getOrNull(0) as? String) ?: ""
                MarkdownNode(md)
            })

            add(ComponentDef(
                name = "Callout",
                group = "Content",
                description = "Inline callout box: type = 'info' | 'success' | 'warning' | 'error'. title + body.",
                argNames = listOf("type", "title", "body"),
                argDescriptions = listOf("Callout type", "Title", "Body text")
            ) { args, _, _ ->
                val type = (args.getOrNull(0) as? String) ?: "info"
                val title = (args.getOrNull(1) as? String) ?: ""
                val body = (args.getOrNull(2) as? String) ?: ""
                CalloutNode(type, title, body)
            })

            add(ComponentDef(
                name = "TextCallout",
                group = "Content",
                description = "Compact one-line callout: (type, text).",
                argNames = listOf("type", "text"),
                argDescriptions = listOf("'info' | 'success' | 'warning' | 'error'", "Inline text")
            ) { args, _, _ ->
                val type = (args.getOrNull(0) as? String) ?: "info"
                val text = (args.getOrNull(1) as? String) ?: ""
                TextCalloutNode(type, text)
            })

            add(ComponentDef(
                name = "Image",
                group = "Content",
                description = "Single image. Renders asynchronously with a loading indicator.",
                argNames = listOf("src", "alt", "aspectRatio"),
                argDescriptions = listOf("Image URL or data URI", "Alt text", "Optional aspect ratio like '16:9'")
            ) { args, _, _ ->
                val src = (args.getOrNull(0) as? String) ?: ""
                val alt = (args.getOrNull(1) as? String) ?: ""
                val ar = (args.getOrNull(2) as? String)
                ImageNode(src, alt, ar)
            })

            add(ComponentDef(
                name = "ImageBlock",
                group = "Content",
                description = "Image with optional caption. (src, alt, caption).",
                argNames = listOf("src", "alt", "caption"),
                argDescriptions = listOf("Image URL", "Alt text", "Caption")
            ) { args, _, _ ->
                val src = (args.getOrNull(0) as? String) ?: ""
                val alt = (args.getOrNull(1) as? String) ?: ""
                val caption = (args.getOrNull(2) as? String)
                ImageBlockNode(src, alt, caption)
            })

            add(ComponentDef(
                name = "ImageGallery",
                group = "Content",
                description = "Horizontally-scrolling gallery of images.",
                argNames = listOf("images"),
                argDescriptions = listOf("Array of {src, alt} objects")
            ) { args, _, _ ->
                val raw = (args.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                val items = raw.mapNotNull { it as? Map<*, *> }
                ImageGalleryNode(items)
            })

            add(ComponentDef(
                name = "CodeBlock",
                group = "Content",
                description = "Monospaced code block. (code, language?).",
                argNames = listOf("code", "language"),
                argDescriptions = listOf("Source code", "Language hint (optional)")
            ) { args, _, _ ->
                val code = (args.getOrNull(0) as? String) ?: ""
                val lang = (args.getOrNull(1) as? String)
                CodeBlockNode(code, lang)
            })

            add(ComponentDef(
                name = "Separator",
                group = "Content",
                description = "Hairline horizontal divider.",
                argNames = listOf("spacing"),
                argDescriptions = listOf("Vertical spacing token: 's' | 'm' | 'l' (default 'm')")
            ) { args, _, _ ->
                val s = gapDp(args.getOrNull(0) as? String)
                Spacer(Modifier.height(s))
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    thickness = 1.dp
                )
                Spacer(Modifier.height(s))
            })

            add(ComponentDef(
                name = "StatusBadge",
                group = "Content",
                description = "Coloured pill: 'success' | 'warning' | 'error' | 'info'.",
                argNames = listOf("text", "level"),
                argDescriptions = listOf("Badge text", "Level")
            ) { args, _, _ ->
                val text = (args.getOrNull(0) as? String) ?: ""
                val level = (args.getOrNull(1) as? String) ?: "info"
                StatusBadgeNode(text, level)
            })

            add(ComponentDef(
                name = "Tag",
                group = "Content",
                description = "Single coloured chip with optional level: 'success' | 'warning' | 'error' | 'info' | 'neutral'.",
                argNames = listOf("text", "level", "size"),
                argDescriptions = listOf("Tag text", "Level", "'sm' | 'md' (default 'md')")
            ) { args, _, _ ->
                val text = (args.getOrNull(0) as? String) ?: ""
                val level = (args.getOrNull(1) as? String) ?: "neutral"
                TagNode(text, level)
            })

            add(ComponentDef(
                name = "TagBlock",
                group = "Content",
                description = "Flow layout of multiple Tag chips.",
                argNames = listOf("tags"),
                argDescriptions = listOf("Array of strings or {text, level} maps")
            ) { args, _, _ ->
                val raw = (args.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                TagBlockNode(raw)
            })

            add(ComponentDef(
                name = "ListBlock",
                group = "Content",
                description = "Vertical list. Items: strings OR {label, value, children} objects OR nested component maps.",
                argNames = listOf("items"),
                argDescriptions = listOf("List items (strings or maps)")
            ) { args, ctx, onAction ->
                val raw = args.getOrNull(0) ?: emptyList<Any?>()
                ListBlockNode(raw, ctx, onAction)
            })

            add(ComponentDef(
                name = "ListItem",
                group = "Content",
                description = "Single list row: (label, value?, children?).",
                argNames = listOf("label", "value", "children"),
                argDescriptions = listOf("Label", "Value text", "Optional children")
            ) { args, ctx, onAction ->
                val label = (args.getOrNull(0) as? String) ?: ""
                val value = args.getOrNull(1)
                val children = (args.getOrNull(2) as? List<*>) ?: emptyList<Any?>()
                SectionItemNode(label, value, children, ctx, onAction)
            })

            add(ComponentDef(
                name = "FollowUpBlock",
                group = "Content",
                description = "List of follow-up suggestions. Tap fires continue_conversation with the suggestion text.",
                argNames = listOf("suggestions"),
                argDescriptions = listOf("Array of suggestion strings")
            ) { args, ctx, onAction ->
                val raw = args.getOrNull(0)
                val suggestions = (raw as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
                FollowUpBlockNode(suggestions, onAction)
            })

            add(ComponentDef(
                name = "FollowUpItem",
                group = "Content",
                description = "Single follow-up chip; tap sends a continue_conversation action.",
                argNames = listOf("text"),
                argDescriptions = listOf("Suggestion text")
            ) { args, ctx, onAction ->
                val text = (args.getOrNull(0) as? String) ?: ""
                FollowUpItemNode(text, onAction)
            })

            // ─── Data ─────────────────────────────────────────────────────
            add(ComponentDef(
                name = "Table",
                group = "Data",
                description = "Data table with Cols and rows.",
                argNames = listOf("columns", "rows", "compact"),
                argDescriptions = listOf("Array of Col('Header','field')", "Array of row objects", "Compact mode (default false)")
            ) { args, _, _ ->
                val rawCols = (args.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                val cols: List<Pair<String, String>> = rawCols.mapNotNull { col ->
                    when (col) {
                        is Map<*, *> -> {
                            val colArgs = col["args"] as? List<*>
                            val title = (colArgs?.getOrNull(0) ?: col["title"])?.toString()
                                ?: return@mapNotNull null
                            val field = (colArgs?.getOrNull(1) ?: col["field"])?.toString() ?: title
                            title to field
                        }
                        is String -> col to col
                        else -> col?.toString()?.let { it to it }
                    }
                }
                val rows = (args.getOrNull(1) as? List<Map<String, Any?>>) ?: emptyList()
                val compact = args.getOrNull(2) == true
                TableBlock(cols, rows, compact)
            })

            add(ComponentDef(
                name = "Col",
                group = "Data",
                description = "Column definition: (title, field, type?). type: 'string' | 'number' | 'date'.",
                argNames = listOf("title", "field", "type"),
                argDescriptions = listOf("Header text", "Field name on each row", "Cell type (default 'string')")
            ) { _, _, _ -> /* rendered via Table */ })

            add(ComponentDef(
                name = "BarChart",
                group = "Data",
                description = "Vertical bar chart: (labels, [Series('Label', values)]).",
                argNames = listOf("labels", "series", "title"),
                argDescriptions = listOf("X-axis labels", "Series list", "Optional title")
            ) { args, _, _ ->
                val labels = (args.getOrNull(0) as? List<*>)?.map { it?.toString() ?: "" } ?: emptyList()
                val series = (args.getOrNull(1) as? List<*>)?.mapNotNull { parseSeries(it) } ?: emptyList()
                val title = (args.getOrNull(2) as? String)
                BarChartNode(labels, series, title)
            })

            add(ComponentDef(
                name = "LineChart",
                group = "Data",
                description = "Line chart: (labels, [Series('Label', values)]).",
                argNames = listOf("labels", "series", "title"),
                argDescriptions = listOf("X-axis labels", "Series list", "Optional title")
            ) { args, _, _ ->
                val labels = (args.getOrNull(0) as? List<*>)?.map { it?.toString() ?: "" } ?: emptyList()
                val series = (args.getOrNull(1) as? List<*>)?.mapNotNull { parseSeries(it) } ?: emptyList()
                val title = (args.getOrNull(2) as? String)
                LineChartNode(labels, series, title)
            })

            add(ComponentDef(
                name = "AreaChart",
                group = "Data",
                description = "Stacked area chart: (labels, [Series]).",
                argNames = listOf("labels", "series", "title"),
                argDescriptions = listOf("X-axis labels", "Series list", "Optional title")
            ) { args, _, _ ->
                val labels = (args.getOrNull(0) as? List<*>)?.map { it?.toString() ?: "" } ?: emptyList()
                val series = (args.getOrNull(1) as? List<*>)?.mapNotNull { parseSeries(it) } ?: emptyList()
                val title = (args.getOrNull(2) as? String)
                AreaChartNode(labels, series, title)
            })

            add(ComponentDef(
                name = "PieChart",
                group = "Data",
                description = "Pie or donut chart: (labels, values, variant?). variant: 'pie' | 'donut'.",
                argNames = listOf("labels", "values", "variant", "title"),
                argDescriptions = listOf("Slice labels", "Slice values", "'pie' | 'donut' (default 'pie')", "Optional title")
            ) { args, _, _ ->
                val labels = (args.getOrNull(0) as? List<*>)?.map { it?.toString() ?: "" } ?: emptyList()
                val values = (args.getOrNull(1) as? List<Number>)?.map { it.toDouble() } ?: emptyList()
                val variant = (args.getOrNull(2) as? String) ?: "pie"
                val title = (args.getOrNull(3) as? String)
                PieChartNode(labels, values, variant, title)
            })

            add(ComponentDef(
                name = "RadarChart",
                group = "Data",
                description = "Radar chart: (axes, [Series]).",
                argNames = listOf("axes", "series", "title"),
                argDescriptions = listOf("Axis labels", "Series list", "Optional title")
            ) { args, _, _ ->
                val axes = (args.getOrNull(0) as? List<*>)?.map { it?.toString() ?: "" } ?: emptyList()
                val series = (args.getOrNull(1) as? List<*>)?.mapNotNull { parseSeries(it) } ?: emptyList()
                val title = (args.getOrNull(2) as? String)
                RadarChartNode(axes, series, title)
            })

            add(ComponentDef(
                name = "HorizontalBarChart",
                group = "Data",
                description = "Horizontal bar chart: (labels, [Series]).",
                argNames = listOf("labels", "series", "title"),
                argDescriptions = listOf("Y-axis labels", "Series list", "Optional title")
            ) { args, _, _ ->
                val labels = (args.getOrNull(0) as? List<*>)?.map { it?.toString() ?: "" } ?: emptyList()
                val series = (args.getOrNull(1) as? List<*>)?.mapNotNull { parseSeries(it) } ?: emptyList()
                val title = (args.getOrNull(2) as? String)
                HorizontalBarChartNode(labels, series, title)
            })

            add(ComponentDef(
                name = "RadialChart",
                group = "Data",
                description = "Single radial progress chart: (value, max, label?, variant?). variant: 'gauge' | 'progress'.",
                argNames = listOf("value", "max", "label", "variant"),
                argDescriptions = listOf("Current value", "Max value", "Optional label", "'gauge' | 'progress' (default 'gauge')")
            ) { args, _, _ ->
                val v = (args.getOrNull(0) as? Number)?.toDouble() ?: 0.0
                val max = (args.getOrNull(1) as? Number)?.toDouble() ?: 100.0
                val label = (args.getOrNull(2) as? String)
                val variant = (args.getOrNull(3) as? String) ?: "gauge"
                RadialChartNode(v, max, label, variant)
            })

            add(ComponentDef(
                name = "SingleStackedBarChart",
                group = "Data",
                description = "Horizontal stacked bar of segments: (segments, label?). segments: array of {value, color?, label?}.",
                argNames = listOf("segments", "label"),
                argDescriptions = listOf("Array of segments", "Optional label")
            ) { args, _, _ ->
                val segs = (args.getOrNull(0) as? List<Map<String, Any?>>) ?: emptyList()
                val label = (args.getOrNull(1) as? String)
                SingleStackedBarNode(segs, label)
            })

            add(ComponentDef(
                name = "ScatterChart",
                group = "Data",
                description = "Scatter chart: (series, xLabel, yLabel?).",
                argNames = listOf("series", "xLabel", "yLabel", "title"),
                argDescriptions = listOf("Array of ScatterSeries", "X-axis label", "Y-axis label", "Optional title")
            ) { args, _, _ ->
                val raw = (args.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                val series = raw.mapNotNull { parseScatterSeries(it) }
                val xLabel = (args.getOrNull(1) as? String)
                val yLabel = (args.getOrNull(2) as? String)
                val title = (args.getOrNull(3) as? String)
                ScatterChartNode(series, xLabel, yLabel, title)
            })

            add(ComponentDef(
                name = "ScatterSeries",
                group = "Data",
                description = "Collection of Point(x, y) for a scatter chart: (name, [Point], color?).",
                argNames = listOf("name", "points", "color"),
                argDescriptions = listOf("Series name", "Array of Point", "Color hex (#RRGGBB)")
            ) { _, _, _ -> /* rendered via ScatterChart */ })

            add(ComponentDef(
                name = "Point",
                group = "Data",
                description = "Scatter point: (x, y, label?).",
                argNames = listOf("x", "y", "label"),
                argDescriptions = listOf("X value", "Y value", "Optional label")
            ) { _, _, _ -> /* rendered via ScatterChart */ })

            add(ComponentDef(
                name = "Series",
                group = "Data",
                description = "Chart series: (name, values, color?).",
                argNames = listOf("name", "values", "color"),
                argDescriptions = listOf("Series name", "Array of values", "Color hex (#RRGGBB)")
            ) { _, _, _ -> /* rendered via parent chart */ })

            // ─── Forms ────────────────────────────────────────────────────
            add(ComponentDef(
                name = "Form",
                group = "Forms",
                description = "Top-level form container: (name, buttons, controls). buttons is a Buttons(...) wrapper. Triggers validation on submit.",
                argNames = listOf("name", "buttons", "controls"),
                argDescriptions = listOf("Form name", "Buttons(...) container", "Array of FormControl")
            ) { args, ctx, onAction ->
                val name = (args.getOrNull(0) as? String) ?: "form"
                val buttons = (args.getOrNull(1) as? Map<*, *>)
                val controls = (args.getOrNull(2) as? List<*>) ?: emptyList<Any?>()
                FormContainer(name, buttons, controls, ctx, onAction)
            })

            add(ComponentDef(
                name = "FormControl",
                group = "Forms",
                description = "Single field: (label, field). field is Input/TextArea/Select/DatePicker/Slider/CheckBoxGroup/RadioGroup/SwitchGroup.",
                argNames = listOf("label", "field"),
                argDescriptions = listOf("Field label", "Inner field component")
            ) { args, ctx, onAction ->
                val label = (args.getOrNull(0) as? String) ?: ""
                val field = args.getOrNull(1)
                FormControlNode(label, field, ctx, onAction)
            })

            add(ComponentDef(
                name = "Input",
                group = "Forms",
                description = "Text input: (name, placeholder, type, validation?, ${'$'}binding?). type: 'text' | 'password' | 'email' | 'number' | 'url' | 'tel'.",
                argNames = listOf("name", "placeholder", "type", "validation", "value"),
                argDescriptions = listOf("Field name", "Placeholder text", "Input type", "Validation rules", "${'$'}state name (two-way bind)")
            ) { args, ctx, onAction ->
                val name = (args.getOrNull(0) as? String) ?: ""
                val placeholder = (args.getOrNull(1) as? String) ?: ""
                val type = (args.getOrNull(2) as? String) ?: "text"
                val validation = args.getOrNull(3)
                val binding = (args.getOrNull(4) as? String)?.removePrefix("$")
                InputNode(name, placeholder, type, validation, binding, ctx, onAction)
            })

            add(ComponentDef(
                name = "TextArea",
                group = "Forms",
                description = "Multi-line input: (name, placeholder, rows, ${'$'}binding?).",
                argNames = listOf("name", "placeholder", "rows", "value"),
                argDescriptions = listOf("Field name", "Placeholder", "Number of rows (default 4)", "${'$'}state name")
            ) { args, ctx, onAction ->
                val name = (args.getOrNull(0) as? String) ?: ""
                val placeholder = (args.getOrNull(1) as? String) ?: ""
                val rows = (args.getOrNull(2) as? Number)?.toInt() ?: 4
                val binding = (args.getOrNull(3) as? String)?.removePrefix("$")
                TextAreaNode(name, placeholder, rows, binding, ctx, onAction)
            })

            add(ComponentDef(
                name = "Select",
                group = "Forms",
                description = "Dropdown: (name, items, ${'$'}binding?, validation?). items: array of SelectItem('value', 'Label').",
                argNames = listOf("name", "items", "validation", "value"),
                argDescriptions = listOf("Field name", "Array of SelectItem", "Validation", "${'$'}state name")
            ) { args, ctx, onAction ->
                val name = (args.getOrNull(0) as? String) ?: ""
                val items = (args.getOrNull(1) as? List<*>)?.mapNotNull { parseSelectItem(it) } ?: emptyList()
                val validation = args.getOrNull(2)
                val binding = (args.getOrNull(3) as? String)?.removePrefix("$")
                SelectNode(name, items, validation, binding, ctx, onAction)
            })

            add(ComponentDef(
                name = "SelectItem",
                group = "Forms",
                description = "Select option: (value, label).",
                argNames = listOf("value", "label"),
                argDescriptions = listOf("Stored value", "Display label")
            ) { _, _, _ -> /* rendered via Select */ })

            add(ComponentDef(
                name = "DatePicker",
                group = "Forms",
                description = "Date input: (name, label, ${'$'}binding?).",
                argNames = listOf("name", "label", "value"),
                argDescriptions = listOf("Field name", "Label", "${'$'}state name (stores ms timestamp)")
            ) { args, ctx, onAction ->
                val name = (args.getOrNull(0) as? String) ?: ""
                val label = (args.getOrNull(1) as? String) ?: name
                val binding = (args.getOrNull(2) as? String)?.removePrefix("$")
                DatePickerNode(name, label, binding, ctx, onAction)
            })

            add(ComponentDef(
                name = "Slider",
                group = "Forms",
                description = "Numeric slider: (name, label, min, max, step, ${'$'}binding?).",
                argNames = listOf("name", "label", "min", "max", "step", "value"),
                argDescriptions = listOf("Field name", "Label", "Min (default 0)", "Max (default 100)", "Step (default 1)", "${'$'}state name")
            ) { args, ctx, onAction ->
                val name = (args.getOrNull(0) as? String) ?: ""
                val label = (args.getOrNull(1) as? String) ?: name
                val min = (args.getOrNull(2) as? Number)?.toFloat() ?: 0f
                val max = (args.getOrNull(3) as? Number)?.toFloat() ?: 100f
                val step = (args.getOrNull(4) as? Number)?.toFloat() ?: 1f
                val binding = (args.getOrNull(5) as? String)?.removePrefix("$")
                SliderNode(name, label, min, max, step, binding, ctx, onAction)
            })

            add(ComponentDef(
                name = "CheckBoxGroup",
                group = "Forms",
                description = "Multi-select checkboxes: (name, label, items, ${'$'}binding?).",
                argNames = listOf("name", "label", "items", "value"),
                argDescriptions = listOf("Field name", "Label", "Array of SelectItem", "${'$'}state name (array)")
            ) { args, ctx, onAction ->
                val name = (args.getOrNull(0) as? String) ?: ""
                val label = (args.getOrNull(1) as? String) ?: name
                val items = (args.getOrNull(2) as? List<*>)?.mapNotNull { parseSelectItem(it) } ?: emptyList()
                val binding = (args.getOrNull(3) as? String)?.removePrefix("$")
                CheckBoxGroupNode(name, label, items, binding, ctx, onAction)
            })

            add(ComponentDef(
                name = "RadioGroup",
                group = "Forms",
                description = "Single-select radios: (name, label, items, ${'$'}binding?).",
                argNames = listOf("name", "label", "items", "value"),
                argDescriptions = listOf("Field name", "Label", "Array of SelectItem", "${'$'}state name")
            ) { args, ctx, onAction ->
                val name = (args.getOrNull(0) as? String) ?: ""
                val label = (args.getOrNull(1) as? String) ?: name
                val items = (args.getOrNull(2) as? List<*>)?.mapNotNull { parseSelectItem(it) } ?: emptyList()
                val binding = (args.getOrNull(3) as? String)?.removePrefix("$")
                RadioGroupNode(name, label, items, binding, ctx, onAction)
            })

            add(ComponentDef(
                name = "SwitchGroup",
                group = "Forms",
                description = "Toggle switches: (name, label, items, ${'$'}binding?).",
                argNames = listOf("name", "label", "items", "value"),
                argDescriptions = listOf("Field name", "Label", "Array of SelectItem", "${'$'}state name (object of bools)")
            ) { args, ctx, onAction ->
                val name = (args.getOrNull(0) as? String) ?: ""
                val label = (args.getOrNull(1) as? String) ?: name
                val items = (args.getOrNull(2) as? List<*>)?.mapNotNull { parseSelectItem(it) } ?: emptyList()
                val binding = (args.getOrNull(3) as? String)?.removePrefix("$")
                SwitchGroupNode(name, label, items, binding, ctx, onAction)
            })

            // ─── Interactive ──────────────────────────────────────────────
            add(ComponentDef(
                name = "Button",
                group = "Interactive",
                description = "Tappable button. action is Action([...]). variant: 'primary' | 'secondary' | 'text' | 'danger'.",
                argNames = listOf("label", "action", "variant"),
                argDescriptions = listOf("Button label", "Action([...])", "Style variant")
            ) { args, ctx, onAction ->
                val label = (args.getOrNull(0) as? String) ?: "Button"
                val actionExpr = args.getOrNull(1) as? Expr.Action
                val variant = (args.getOrNull(2) as? String) ?: "primary"
                ButtonNode(label, actionExpr, variant, ctx, onAction)
            })

            add(ComponentDef(
                name = "Buttons",
                group = "Interactive",
                description = "Container for multiple buttons. Pass an array of Button instances.",
                argNames = listOf("buttons", "align"),
                argDescriptions = listOf("Array of Button", "'start' | 'center' | 'end' (default 'end')")
            ) { args, ctx, onAction ->
                val buttons = (args.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                val align = parseJustify(args.getOrNull(1) as? String)
                ButtonsContainer(buttons, align, ctx, onAction)
            })

            add(ComponentDef(
                name = "Carousel",
                group = "Interactive",
                description = "Horizontally-scrolling card list. (children).",
                argNames = listOf("children"),
                argDescriptions = listOf("Children components")
            ) { args, ctx, onAction ->
                val children = (args.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                CarouselNode(children, ctx, onAction)
            })

            // ─── New content components (OpenClaw-OS parity) ─────────────

            add(ComponentDef(
                name = "Heading",
                group = "Content",
                description = "Semantic heading with size (h1|h2|h3) and optional subtitle/level.",
                argNames = listOf("text", "level", "subtitle"),
                argDescriptions = listOf(
                    "Heading text",
                    "'h1' | 'h2' | 'h3' (default 'h2')",
                    "optional secondary line"
                )
            ) { args, _, _ ->
                val text = (args.getOrNull(0) as? String) ?: ""
                val level = (args.getOrNull(1) as? String) ?: "h2"
                val subtitle = args.getOrNull(2)?.toString()
                HeadingNode(text, level, subtitle)
            })

            add(ComponentDef(
                name = "Link",
                group = "Content",
                description = "Clickable hyperlink. Use for inline references and external resources.",
                argNames = listOf("label", "url"),
                argDescriptions = listOf("Visible label", "URL to open on click")
            ) { args, ctx, onAction ->
                val label = (args.getOrNull(0) as? String) ?: ""
                val url = (args.getOrNull(1) as? String) ?: ""
                LinkNode(label, url, onAction)
            })

            add(ComponentDef(
                name = "Divider",
                group = "Content",
                description = "Horizontal rule separator.",
                argNames = listOf("thickness"),
                argDescriptions = listOf("optional, 'thin' | 'thick' (default 'thin')")
            ) { _, _, _ -> DividerNode() })

            add(ComponentDef(
                name = "Hero",
                group = "Content",
                description = "Large banner with title, subtitle, optional CTA button. Use for top-of-page emphasis.",
                argNames = listOf("title", "subtitle", "cta", "action"),
                argDescriptions = listOf(
                    "Big headline",
                    "Optional subtitle",
                    "Optional CTA label",
                    "Optional Action([...]) for the CTA"
                )
            ) { args, ctx, onAction ->
                val title = (args.getOrNull(0) as? String) ?: ""
                val subtitle = args.getOrNull(1)?.toString()
                val cta = args.getOrNull(2)?.toString()
                val action = args.getOrNull(3) as? Expr.Action
                HeroNode(title, subtitle, cta, action, ctx, onAction)
            })

            // ─── Data display components ──────────────────────────────────

            add(ComponentDef(
                name = "StatCard",
                group = "Data",
                description = "Big number + label. Use for KPI tiles, metrics, dashboards. variant: 'default' | 'success' | 'danger' | 'warning'.",
                argNames = listOf("label", "value", "variant", "delta"),
                argDescriptions = listOf(
                    "Small label (e.g. 'Revenue')",
                    "Big value (e.g. '$12,400' or 1234)",
                    "optional, 'default' | 'success' | 'danger' | 'warning'",
                    "optional, change indicator (e.g. '+12%')"
                )
            ) { args, _, _ ->
                val label = (args.getOrNull(0) as? String) ?: ""
                val value = args.getOrNull(1)
                val variant = (args.getOrNull(2) as? String) ?: "default"
                val delta = args.getOrNull(3)?.toString()
                StatCardNode(label, value, variant, delta)
            })

            add(ComponentDef(
                name = "Metric",
                group = "Data",
                description = "Compact inline metric — label + value side-by-side.",
                argNames = listOf("label", "value"),
                argDescriptions = listOf("Label text", "Value")
            ) { args, _, _ ->
                val label = (args.getOrNull(0) as? String) ?: ""
                val value = args.getOrNull(1)
                MetricNode(label, value)
            })

            add(ComponentDef(
                name = "KpiCard",
                group = "Data",
                description = "Alias for StatCard with extra subtitle line. Use for richer KPI tiles.",
                argNames = listOf("label", "value", "subtitle", "trend"),
                argDescriptions = listOf(
                    "Label",
                    "Big value",
                    "optional, subtitle line",
                    "optional, 'up' | 'down' | 'flat' (default 'flat')"
                )
            ) { args, _, _ ->
                val label = (args.getOrNull(0) as? String) ?: ""
                val value = args.getOrNull(1)
                val subtitle = args.getOrNull(2)?.toString()
                val trend = (args.getOrNull(3) as? String) ?: "flat"
                KpiCardNode(label, value, subtitle, trend)
            })

            add(ComponentDef(
                name = "List",
                group = "Data",
                description = "Vertical list of items. Each item is a ListItem(label, value, hint). Use for key-value pairs and structured listings.",
                argNames = listOf("items"),
                argDescriptions = listOf("Array of ListItem")
            ) { args, ctx, onAction ->
                val items = (args.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                ListNode(items, ctx, onAction)
            })

            add(ComponentDef(
                name = "ListItem",
                group = "Data",
                description = "Single list row: (label, value, hint?).",
                argNames = listOf("label", "value", "hint"),
                argDescriptions = listOf("Label", "Value (string/number)", "Optional hint text")
            ) { _, _, _ -> /* rendered via List / ListBlock */ })

            // ─── Loading & status ─────────────────────────────────────────

            add(ComponentDef(
                name = "Spinner",
                group = "Loading",
                description = "Animated loading spinner. Use while data is fetching.",
                argNames = listOf("size"),
                argDescriptions = listOf("optional, 'small' | 'medium' | 'large' (default 'medium')")
            ) { args, _, _ ->
                val size = (args.getOrNull(0) as? String) ?: "medium"
                SpinnerNode(size)
            })

            add(ComponentDef(
                name = "Skeleton",
                group = "Loading",
                description = "Skeleton placeholder. count = number of rows (default 3).",
                argNames = listOf("count", "height"),
                argDescriptions = listOf("optional, row count (default 3)", "optional, row height in dp (default 16)")
            ) { args, _, _ ->
                val count = (args.getOrNull(0) as? Number)?.toInt() ?: 3
                val height = (args.getOrNull(1) as? Number)?.toInt() ?: 16
                SkeletonNode(count, height)
            })

            add(ComponentDef(
                name = "TableSkeleton",
                group = "Loading",
                description = "Skeleton for a table — (rows, columns). Use while Table data is fetching.",
                argNames = listOf("rows", "columns"),
                argDescriptions = listOf("optional, row count (default 5)", "optional, column count (default 4)")
            ) { args, _, _ ->
                val rows = (args.getOrNull(0) as? Number)?.toInt() ?: 5
                val cols = (args.getOrNull(1) as? Number)?.toInt() ?: 4
                TableSkeletonNode(rows, cols)
            })

            add(ComponentDef(
                name = "Progress",
                group = "Status",
                description = "Progress bar. (value, max, label?). value is 0..max; max default 100.",
                argNames = listOf("value", "max", "label"),
                argDescriptions = listOf("Current value (0..max)", "optional, max value (default 100)", "optional, label text")
            ) { args, _, _ ->
                val value = (args.getOrNull(0) as? Number)?.toDouble() ?: 0.0
                val max = (args.getOrNull(1) as? Number)?.toDouble() ?: 100.0
                val label = args.getOrNull(2)?.toString()
                ProgressNode(value, max, label)
            })

            // ─── Interactive helpers ──────────────────────────────────────

            add(ComponentDef(
                name = "Toast",
                group = "Interactive",
                description = "Auto-dismissing toast notification. Renders inline; useful for confirming actions without a Callout.",
                argNames = listOf("message", "variant"),
                argDescriptions = listOf("Toast message", "optional, 'info' | 'success' | 'warning' | 'error' (default 'info')")
            ) { args, _, _ ->
                val msg = (args.getOrNull(0) as? String) ?: ""
                val variant = (args.getOrNull(1) as? String) ?: "info"
                ToastNode(msg, variant)
            })
        }.associateBy { it.name }
    }

    // ─── Library-owned documentation (the prompt walks this) ──────────────

    val docs: LibraryDocs = LibraryDocs(
        syntax = SyntaxSummary(
            statementForms = listOf(
                "identifier = Expression            (component instance)",
                "\$identifier = defaultValue         (state variable, bindable)",
                "identifier = Query(\"tool\", args, defaults, refreshSec?)   (data fetch)",
                "identifier = Mutation(\"tool\", args) (data write)"
            ),
            expressionForms = listOf(
                "\"text\" | 123 | true | false | null | [a,b] | {key:val}",
                "identifier | \$identifier | a.b | a?b:c | a+b | a==b",
                "@Name(args)  (built-in: @Count, @Filter, @Sort, @Each, @Map, @Reduce, @GroupBy, @Slice, @Concat, @Join, @Split, @Round, @Sum, @Avg, @Min, @Max, @Abs, @Floor, @Ceil, @First, @Last, @Coalesce, @IfNull, @Now, @Date, @Today, @FormatDate)"
            ),
            actionStepForms = listOf(
                "@Set(\$var, value)        — change a reactive variable",
                "@Reset(\$v1, \$v2)         — restore to declared defaults",
                "@Run(ref)                 — execute a Mutation or re-fetch a Query",
                "@ToAssistant(\"msg\")       — send a message back to the LLM",
                "@OpenUrl(\"url\")          — open URL in a new tab",
                "@CopyToClipboard(\"text\") — copy text to the system clipboard",
                "@ShowToast(\"msg\")        — show a brief system toast",
                "@Navigate(\"route\")       — navigate to an in-app route",
                "@SetFocus(\"field\")       — focus a form field by name",
                "@ScrollTo(\"id\")          — scroll a render-node into view"
            )
        ),
        examples = listOf(
            ExampleBlock(
                title = "Status card with follow-up",
                source = """
                    ${'$'}range = "7"
                    data = Query("list_things", {range: ${'$'}range}, {rows: []}, 30)
                    root = Card([
                      Stack([
                        Text("Status: live", "h3", "bold"),
                        StatusBadge("ok", "success"),
                        Table(
                          [Col("Name", "name"), Col("Date", "date")],
                          data.rows
                        ),
                      ], "col", "m"),
                      FollowUpBlock(["Show more", "Refresh"]),
                    ])
                """.trimIndent()
            ),
            ExampleBlock(
                title = "Static table",
                source = """
                    root = Card([
                      Text("Top 3", "h2"),
                      Table(
                        [Col("Name", "name"), Col("Score", "score")],
                        [{name: "Ada", score: 99}, {name: "Linus", score: 95}]
                      ),
                    ])
                """.trimIndent()
            ),
            ExampleBlock(
                title = "Form with bound state and an action button",
                source = """
                    ${'$'}days = "7"
                    applyBtn = Button("Apply", Action([@Set(${'$'}days, "30"), @Run(data)]))
                    root = Card([
                      Select("Range", ${'$'}days, ["7","30","90"]),
                      applyBtn,
                    ])
                """.trimIndent(),
                requires = setOf(FeatureFlag.BINDINGS)
            ),
            ExampleBlock(
                title = "Line chart from query",
                source = """
                    data = Query("get_analytics", {days: 7}, {rows: []})
                    root = Card([
                      CardHeader("Daily Events"),
                      LineChart(
                        data.rows.day,
                        [Series("Events", data.rows.events)]
                      ),
                    ])
                """.trimIndent()
            ),
            ExampleBlock(
                title = "Modal with edit form",
                source = """
                    ${'$'}showEdit = false
                    ${'$'}editTitle = ""
                    saveBtn = Button("Save", Action([@Set(${'$'}showEdit, false)]))
                    editForm = Form("edit", Buttons([saveBtn]), [
                      FormControl("Title", Input("editTitle", "", "text", null, ${'$'}editTitle))
                    ])
                    root = Card([
                      Button("Edit", Action([@Set(${'$'}editTitle, "x"), @Set(${'$'}showEdit, true)])),
                      Modal("Edit Item", ${'$'}showEdit, [editForm])
                    ])
                """.trimIndent()
            )
        ),
        rules = listOf(
            "Wrap every GenUI block in <genui>...</genui>.",
            "ONE statement per line. root = Card([...]) is the entry point.",
            "All children of Card must be a single array.",
            "For two-way binding: write Select('Range', \$range, ...) — bare \$name, no quotes.",
            "For actions: Button('Save', Action([@Set(\$x, v), @Run(data)])).",
            "If unsure, default to Text + Stack + Button. No raw HTML, no JS.",
            "Use GenUI for: status updates, structured results, tables, forms, charts, follow-ups.",
            "Don't use GenUI for: prose, code blocks, or anything that fits in markdown.",
            "Positional args only — Stack([a], 'row', 'l'), NOT Stack([a], direction: 'row').",
            "Forward references allowed. Define `root` first, then children breadth-first.",
            "Use @Each(arr, var, template) for per-row rendering. Example: @Each(data.rows, 'r', Text(r.name)).",
            "Available system tools (Android): get_device_location, send_notification, toast, take_photo, read_file, get_notifications, get_system_setting, list_installed_apps, text_to_speech, speech_to_text, calendar_*, contacts_*, and 100+ more.",
            "Mini apps generated via create_mini_app are also GenUI Lang programs — they can include Android system queries."
        ),
        builtins = BuiltinDocs(
            name = "Built-ins (@-prefixed functions)",
            signatures = listOf(
                "@Count(arr)", "@Sum(arr)", "@Avg(arr)", "@Min(arr)", "@Max(arr)",
                "@First(arr)", "@Last(arr)",
                "@Filter(arr, field, op, val)", "@Sort(arr, field, dir)",
                "@Map(arr, field)", "@Reduce(arr, field, initial)", "@GroupBy(arr, field)",
                "@Slice(arr, start, end)", "@Concat(a, b, c)", "@Join(arr, sep)", "@Split(str, sep)",
                "@Round(n, digits)", "@Abs(n)", "@Floor(n)", "@Ceil(n)",
                "@Coalesce(a, b, ...)", "@IfNull(a, b)",
                "@Now()", "@Date(ts?)", "@Today(ts?)", "@FormatDate(ts, pattern)",
                "@Each(arr, varName, template)"
            ),
            brief = "Aggregates, filtering, sorting, mapping, reduction, grouping, slicing, " +
                "numeric helpers, null-coalescing, and date helpers. " +
                "Included when toolCalls or bindings is enabled."
        ),
        featureFlagDocs = mapOf(
            FeatureFlag.TOOL_CALLS to """
                Query / Mutation procedure:
                  data = Query("tool_name", {arg1: ${'$'}x}, {rows: []}, 30)
                  data.rows.x  — access fields (array pluck works: data.rows.title)
                  result = Mutation("tool_name", {arg: ${'$'}x})
                  result.status / result.error — check success/failure
                  Use inside an Action: Button("Submit", Action([@Run(result), @Set(${'$'}x, v)]))
            """.trimIndent(),
            FeatureFlag.BINDINGS to """
                ${'$'}variable rules:
                  ${'$'}days = "7"               — declare with default
                  Select("Range", ${'$'}days, ...) — two-way bind
                  @Set(${'$'}days, "30")          — change inside Action([...])
                  Queries that reference ${'$'}vars in their args auto-re-fetch.
            """.trimIndent(),
            FeatureFlag.EDIT_MODE to """
                Edit mode: only changed statements are emitted.
                Unchanged statements are kept from the previous version.
            """.trimIndent(),
            FeatureFlag.INLINE_MODE to """
                Inline mode: respond with plain text for explanations and
                with <genui>...</genui> only when producing UI.
            """.trimIndent()
        )
    )

    fun prompt(options: PromptOptions = PromptOptions()): String =
        LibraryPromptGenerator.generate(this, options)
}

// ═══════════════════════════════════════════════════════════════════════════
// Utility helpers
// ═══════════════════════════════════════════════════════════════════════════

internal fun gapDp(s: String?): Dp = when (s) {
    "s" -> 4.dp
    "l" -> 16.dp
    "xl" -> 24.dp
    else -> 8.dp
}

internal fun parseAlign(s: String?): Alignment.Vertical = when (s) {
    "center" -> Alignment.CenterVertically
    "end" -> Alignment.Bottom
    "stretch" -> Alignment.CenterVertically // approximated; Row uses Alignment.Top
    else -> Alignment.Top
}

internal fun parseJustify(s: String?): Arrangement.Horizontal = when (s) {
    "center" -> Arrangement.Center
    "end" -> Arrangement.End
    "space-between" -> Arrangement.SpaceBetween
    "space-around" -> Arrangement.SpaceAround
    else -> Arrangement.Start
}

internal fun parseTextAlign(s: String?): TextAlign = when (s) {
    "center" -> TextAlign.Center
    "end" -> TextAlign.End
    else -> TextAlign.Start
}

internal fun parseSeries(node: Any?): Triple<String, List<Double>, String?>? {
    if (node !is Map<*, *>) return null
    val args = node["args"] as? List<*>
    val name = (args?.getOrNull(0) ?: node["name"])?.toString() ?: return null
    val values = (args?.getOrNull(1) ?: node["values"]) as? List<*>
    val numeric = values?.mapNotNull { (it as? Number)?.toDouble() } ?: emptyList()
    val color = (args?.getOrNull(2) ?: node["color"])?.toString()
    return Triple(name, numeric, color)
}

internal fun parseSelectItem(node: Any?): Pair<String, String>? {
    return when (node) {
        is Map<*, *> -> {
            val args = node["args"] as? List<*>
            val value = (args?.getOrNull(0) ?: node["value"])?.toString() ?: return null
            val label = (args?.getOrNull(1) ?: node["label"])?.toString() ?: value
            value to label
        }
        is String -> node to node
        else -> null
    }
}

internal fun parseScatterSeries(node: Any?): Pair<String, List<Triple<Double, Double, String?>>>? {
    if (node !is Map<*, *>) return null
    val args = node["args"] as? List<*>
    val name = (args?.getOrNull(0) ?: node["name"])?.toString() ?: return null
    val rawPoints = (args?.getOrNull(1) ?: node["points"]) as? List<*> ?: return null
    val pts = rawPoints.mapNotNull { p ->
        if (p !is Map<*, *>) return@mapNotNull null
        val pa = p["args"] as? List<*>
        val x = (pa?.getOrNull(0) ?: p["x"]) as? Number ?: return@mapNotNull null
        val y = (pa?.getOrNull(1) ?: p["y"]) as? Number ?: return@mapNotNull null
        val label = (pa?.getOrNull(2) ?: p["label"])?.toString()
        Triple(x.toDouble(), y.toDouble(), label)
    }
    return name to pts
}
