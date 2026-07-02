package com.twent.util

/**
 * e.g.: {"arg1": "val"} -> <param name="arg1">val</param>
 */
class StreamingJsonXmlConverter {

    /**
     * XML streamevent
     */
    sealed class Event {
        data class Tag(val text: String) : Event()
        data class Content(val text: String) : Event()
    }

    private enum class State {
        WAIT_BRACE,      // waitstartstart {
        WAIT_KEY_QUOTE,  // wait Key startstart "
        READ_KEY,        //  Key content
        WAIT_COLON,      // wait :
        WAIT_VALUE,      // wait Value
        READ_STRING,     //  String Value
        READ_PRIMITIVE,  //  Primitive Value
        ESCAPE,          // process
        UNICODE_ESCAPE,  // Unicode 
        WAIT_COMMA       // wait , or }
    }

    private var state = State.WAIT_BRACE
    private val buffer = StringBuilder()
    private var unicodeCount = 0
    private var primitiveNestingDepth = 0
    private var primitiveInString = false
    private var primitiveEscape = false
    private var readingComplexValue = false

    private fun resetPrimitiveTracking() {
        primitiveNestingDepth = 0
        primitiveInString = false
        primitiveEscape = false
        readingComplexValue = false
    }

    private fun emitPrimitiveParam(events: MutableList<Event>) {
        events.add(Event.Content(escapeXml(buffer.toString())))
        events.add(Event.Tag("</param>"))
        buffer.setLength(0)
        resetPrimitiveTracking()
    }

    /**
     */
    fun feed(chunk: String): List<Event> {
        val events = mutableListOf<Event>()

        for (c in chunk) {
            when (state) {
                State.WAIT_BRACE -> if (c == '{') state = State.WAIT_KEY_QUOTE
                State.WAIT_KEY_QUOTE -> {
                    if (c == '"') {
                        state = State.READ_KEY
                        buffer.setLength(0)
                    } else if (c == '}') {
                    }
                }
                State.READ_KEY -> {
                    if (c == '"') {
                        events.add(Event.Tag("\n  <param name=\"${buffer}\">"))
                        state = State.WAIT_COLON
                    } else {
                        if (c != '\\') buffer.append(c)
                    }
                }
                State.WAIT_COLON -> if (c == ':') state = State.WAIT_VALUE
                State.WAIT_VALUE -> {
                    if (!c.isWhitespace()) {
                        if (c == '"') {
                            state = State.READ_STRING
                        } else {
                            state = State.READ_PRIMITIVE
                            buffer.setLength(0)
                            buffer.append(c)
                            readingComplexValue = c == '[' || c == '{'
                            primitiveNestingDepth = if (readingComplexValue) 1 else 0
                            primitiveInString = false
                            primitiveEscape = false
                        }
                    }
                }
                State.READ_STRING -> {
                    if (c == '"') {
                        state = State.WAIT_COMMA
                        events.add(Event.Tag("</param>"))
                    } else if (c == '\\') {
                        state = State.ESCAPE
                    } else {
                        events.add(Event.Content(escapeXml(c.toString())))
                    }
                }
                State.ESCAPE -> {
                    if (c == 'u') {
                        state = State.UNICODE_ESCAPE
                        unicodeCount = 0
                        buffer.setLength(0)
                    } else {
                        val unescaped = when (c) {
                            'n' -> "\n"
                            'r' -> "\r"
                            't' -> "\t"
                            'b' -> "\b"
                            'f' -> "\u000c"
                            '\"' -> "\""
                            '\\' -> "\\"
                            '/' -> "/"
                            else -> c.toString()
                        }
                        events.add(Event.Content(escapeXml(unescaped)))
                        state = State.READ_STRING
                    }
                }
                State.UNICODE_ESCAPE -> {
                    buffer.append(c)
                    unicodeCount++
                    if (unicodeCount == 4) {
                        try {
                            val code = buffer.toString().toInt(16)
                            events.add(Event.Content(escapeXml(code.toChar().toString())))
                        } catch (_: Exception) { }
                        state = State.READ_STRING
                    }
                }
                State.READ_PRIMITIVE -> {
                    if (readingComplexValue) {
                        if (primitiveInString) {
                            buffer.append(c)
                            if (primitiveEscape) {
                                primitiveEscape = false
                            } else if (c == '\\') {
                                primitiveEscape = true
                            } else if (c == '"') {
                                primitiveInString = false
                            }
                        } else {
                            when (c) {
                                '"' -> {
                                    primitiveInString = true
                                    buffer.append(c)
                                }

                                '[', '{' -> {
                                    primitiveNestingDepth++
                                    buffer.append(c)
                                }

                                ']', '}' -> {
                                    primitiveNestingDepth--
                                    buffer.append(c)

                                    if (primitiveNestingDepth == 0) {
                                        emitPrimitiveParam(events)
                                        state = State.WAIT_COMMA
                                    }
                                }

                                else -> buffer.append(c)
                            }
                        }
                    } else {
                        if (c == ',' || c == '}' || c.isWhitespace()) {
                            emitPrimitiveParam(events)

                            if (c == ',') state = State.WAIT_KEY_QUOTE
                            else if (c == '}') state = State.WAIT_BRACE
                            else state = State.WAIT_COMMA
                        } else {
                            buffer.append(c)
                        }
                    }
                }
                State.WAIT_COMMA -> {
                    if (c == ',') state = State.WAIT_KEY_QUOTE
                    else if (c == '}') state = State.WAIT_BRACE
                }
            }
        }
        return events
    }

    /**
     */
    fun flush(): List<Event> {
        val events = mutableListOf<Event>()
        if (state == State.READ_PRIMITIVE && buffer.isNotEmpty()) {
            emitPrimitiveParam(events)
        }
        return events
    }

    /**
     */
    private fun escapeXml(text: String): String {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;")
    }
}
