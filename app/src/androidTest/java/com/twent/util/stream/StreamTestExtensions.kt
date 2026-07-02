package com.twent.util.stream

/**
 */
fun String.asCharStream(): Stream<Char> {
    return this.asSequence().asStream()
} 