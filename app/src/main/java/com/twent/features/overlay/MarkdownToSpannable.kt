package com.twent.features.overlay

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Renders the common subset of GitHub/AI-markdown that the overlay agent (Tappy)
 * produces into a [Spanned] for a plain Android [android.widget.TextView] (the
 * dynamic island has no Compose renderer, so the chat-session markdown engine
 * cannot be reused).
 *
 * Handles, in priority order:
 *  - fenced ``` code blocks (monospace + slightly smaller)
 *  - headings  # / ## / ###  (relative size + bold)
 *  - unordered lists  - / *   and ordered lists  1.    (hanging indent)
 *  - inline ` code   (monospace)
 *  - **bold**, *italic* / _italic_, __underline__
 *  - [text](url) links (bold + underline, kept as plain blue-ish text)
 *  - blank-line paragraph breaks and single line breaks
 *
 * Any markdown that is not recognised is left as literal text, so the reply is
 * ALWAYS readable English rather than raw asterisks/brackets.
 *
 * This is intentionally dependency-free (no Markwon/Compose) so the overlay
 * window never pulls in the markdown/Compose stack.
 */
object MarkdownToSpannable {

    private val CODE_FENCE = Pattern.compile("```(?:[a-zA-Z0-9]*\\n)?([\\s\\S]*?)```")
    private val INLINE_CODE = Pattern.compile("`([^`\\n]+)`")
    private val BOLD = Pattern.compile("\\*\\*([^*\\n]+?)\\*\\*")
    private val ITALIC = Pattern.compile("(?<!\\*)\\*([^*\\n]+?)\\*(?!\\*)")
    private val UNDERSCORE_ITALIC = Pattern.compile("(?<!_)_([^_\\n]+?)_(?!_)")
    private val UNDERSCORE_BOLD = Pattern.compile("__([^_\\n]+?)__")
    private val LINK = Pattern.compile("\\[([^\\]]+)\\]\\(([^)\\s]+)\\)")

    fun render(markdown: String): Spanned {
        val md = markdown.replace("\r\n", "\n").trim()
        val out = SpannableStringBuilder()

        // First pass: pull out fenced code blocks so their contents are not
        // mangled by the inline/heading rules. Replace each with a placeholder
        // line. Re-scan the current buffer each iteration because the indices
        // shift after every replacement.
        val fences = mutableListOf<String>()
        val bodyBuilder = StringBuilder(md)
        var fenceGuard = 0
        while (fenceGuard++ < 100) {
            val m = CODE_FENCE.matcher(bodyBuilder)
            if (!m.find()) break
            val idx = fences.size
            fences.add(m.group(1)?.trim() ?: "")
            bodyBuilder.replace(m.start(), m.end(), "\u0000FENCE$idx\u0000")
        }
        val lines = bodyBuilder.toString().split("\n")

        for (line in lines) {
            val trimmed = line.trim()

            // Fenced code placeholder line.
            val fenceHit = "\u0000FENCE(\\d+)\u0000".toRegex().find(trimmed)
            if (fenceHit != null) {
                val code = fences[fenceHit.groupValues[1].toInt()]
                val start = out.length
                out.append(code).append("\n")
                out.setSpan(TypefaceSpan(Typeface.MONOSPACE), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(RelativeSizeSpan(0.92f), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                continue
            }

            // Headings.
            val heading = "^(#{1,6})\\s+(.*)$".toRegex().find(trimmed)
            if (heading != null) {
                val level = heading.groupValues[1].length
                val start = out.length
                out.append(applyInline(heading.groupValues[2]))
                out.append("\n")
                val size = when (level) {
                    1 -> 1.35f
                    2 -> 1.2f
                    3 -> 1.1f
                    else -> 1.0f
                }
                out.setSpan(RelativeSizeSpan(size), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                continue
            }

            // Unordered list.
            val ul = "^[-*]\\s+(.*)$".toRegex().find(trimmed)
            if (ul != null) {
                appendListLine(out, "•  ", ul.groupValues[1])
                continue
            }

            // Ordered list.
            val ol = "^(\\d+)[.)]\\s+(.*)$".toRegex().find(trimmed)
            if (ol != null) {
                appendListLine(out, "${ol.groupValues[1]}.  ", ol.groupValues[2])
                continue
            }

            // Blank line → paragraph gap.
            if (trimmed.isEmpty()) {
                if (out.isNotEmpty() && out[out.length - 1] != '\n') out.append("\n")
                continue
            }

            // Plain paragraph line (soft line break → space).
            out.append(applyInline(trimmed)).append(" ")
        }

        // Trim trailing whitespace.
        while (out.isNotEmpty() && (out[out.length - 1] == ' ' || out[out.length - 1] == '\n')) {
            out.delete(out.length - 1, out.length)
        }
        return out
    }

    private fun appendListLine(out: SpannableStringBuilder, bullet: String, text: String) {
        out.append(bullet)
        val contentStart = out.length
        out.append(applyInline(text)).append("\n")
        // Hanging indent so wrapped lines align under the text, not the bullet.
        out.setSpan(
            LeadingMarginSpan.Standard(bullet.length * 7),
            contentStart,
            out.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
    }

    /** Applies inline spans (bold/italic/code/links) to a single line of text. */
    private fun applyInline(text: String): Spanned {
        val sb = SpannableStringBuilder(text)
        // Order matters: inline code first (protects its literal contents),
        // then links, then bold, then italics. Each replacement runs to a fixed
        // point so nested patterns are not double-processed.
        replaceAll(sb, INLINE_CODE) { m ->
            setSpan(sb, m, TypefaceSpan(Typeface.MONOSPACE))
            m.group(1) ?: ""
        }
        replaceAll(sb, LINK) { m ->
            setSpan(sb, m, StyleSpan(Typeface.BOLD))
            setSpan(sb, m, UnderlineSpan())
            m.group(1) ?: ""
        }
        replaceAll(sb, BOLD) { m ->
            setSpan(sb, m, StyleSpan(Typeface.BOLD))
            m.group(1) ?: ""
        }
        replaceAll(sb, UNDERSCORE_BOLD) { m ->
            setSpan(sb, m, StyleSpan(Typeface.BOLD))
            m.group(1) ?: ""
        }
        replaceAll(sb, ITALIC) { m ->
            setSpan(sb, m, StyleSpan(Typeface.ITALIC))
            m.group(1) ?: ""
        }
        replaceAll(sb, UNDERSCORE_ITALIC) { m ->
            setSpan(sb, m, StyleSpan(Typeface.ITALIC))
            m.group(1) ?: ""
        }
        return sb
    }

    /**
     * Replaces every [pattern] match in [sb] with [block]'s return value, then
     * applies [block]'s spans (computed against the pre-replace match range) to
     * the POST-replace range — [SpannableStringBuilder.replace] removes EXCLUSIVE
     * spans that sit inside the replaced region, so spans must be re-applied
     * after the text changes.
     */
    private fun replaceAll(
        sb: SpannableStringBuilder,
        pattern: Pattern,
        block: (Matcher) -> String,
    ) {
        var guard = 0
        while (guard++ < 200) {
            val m = pattern.matcher(sb)
            if (!m.find()) break
            val s = m.start()
            val replacement = block(m)
            val spans = pendingSpans.toList()
            pendingSpans.clear()
            sb.replace(s, m.end(), replacement)
            for (apply in spans) apply(s, s + replacement.length)
        }
    }

    /**
     * Scratch holder so [replaceAll]'s [block] can request spans to be applied
     * to the replaced range. Avoids threading extra params through [block].
     */
    private val pendingSpans = mutableListOf<(Int, Int) -> Unit>()

    private fun setSpan(
        sb: SpannableStringBuilder,
        m: Matcher,
        span: Any,
    ) {
        pendingSpans.add { s, e -> sb.setSpan(span, s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }
}
