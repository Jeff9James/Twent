package com.twent.util

/**
 * Decodes the HTML/XML character references that LLM providers and free-tier
 * models leave in streamed text (&quot;, &amp;, &#39;, &lt;, …).
 *
 * Unlike [android.text.Html.fromHtml] this is a pure reference decoder: it does
 * NOT parse or strip tags, so plain text like "a < b" is untouched. Safe for
 * TTS and plain-text display on any thread.
 */
private val NAMED_ENTITIES = mapOf(
    "&quot;" to "\"",
    "&apos;" to "'",
    "&lt;" to "<",
    "&gt;" to ">",
    "&nbsp;" to " ",
    "&hellip;" to "\u2026",
    "&mdash;" to "\u2014",
    "&ndash;" to "\u2013",
    "&rsquo;" to "\u2019",
    "&lsquo;" to "\u2018",
    "&rdquo;" to "\u201D",
    "&ldquo;" to "\u201C",
)

private val NUMERIC_ENTITY_REGEX = Regex("&#(x[0-9a-fA-F]+|[0-9]+);")

fun String.decodeHtmlEntities(): String {
    // &amp; must decode FIRST so an escaped reference like &amp;quot; becomes
    // &quot; and is then decoded by the pass below (single-level decoding).
    var out = replace("&amp;", "&")
    NAMED_ENTITIES.forEach { (entity, replacement) -> out = out.replace(entity, replacement) }
    return NUMERIC_ENTITY_REGEX.replace(out) { m ->
        val body = m.groupValues[1]
        val code = if (body.startsWith("x", ignoreCase = true)) {
            body.substring(1).toIntOrNull(16)
        } else {
            body.toIntOrNull(10)
        }
        if (code != null && code in 0..0x10FFFF) {
            if (code == 160) " " else String(Character.toChars(code))
        } else {
            m.value
        }
    }
}
