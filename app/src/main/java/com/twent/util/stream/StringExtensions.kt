package com.twent.util.stream

import com.twent.util.AppLogger
fun String.stream(): Stream<Char> {
    return stream {
        for (c in this@stream) {
            emit(c)
        }
    }
}
