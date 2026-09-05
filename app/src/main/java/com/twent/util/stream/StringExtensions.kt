package com.twent.util.stream

import com.twent.util.AppLogger
fun String.stream(): Stream<Char> {
    val self = this
    return stream {
        for (c in self) {
            emit(c)
        }
    }
}
