package com.ai.assistance.operit.ui.features.agents.genui

import com.ai.assistance.operit.ui.features.agents.genui.GenUiLangParser.Expr

/**
 * Implementation of all `@`-prefixed built-in functions in OpenUI Lang.
 * Mirrors the Builtin reference from
 * `openui-docs/openui-lang/builtins.mdx` + `specification-v05.mdx`.
 *
 * Each builtin:
 *  - takes a list of EVALUATED positional args (`Any?`) — caller has already
 *    run [GenUiLangParser.parseExpr] on them;
 *  - returns `Any?` (the same shape Query results use, so the renderer
 *    treats them as data).
 *
 * Naming matches the spec exactly: `@Count`, `@Sum`, `@Avg`, `@Min`, `@Max`,
 * `@First`, `@Last`, `@Filter`, `@Sort`, `@Map`, `@Reduce`, `@GroupBy`,
 * `@Slice`, `@Concat`, `@Join`, `@Split`, `@Round`, `@Abs`, `@Floor`, `@Ceil`,
 * `@Coalesce`, `@IfNull`, `@Now`, `@Date`, `@Today`, `@FormatDate`,
 * `@Each` (template iteration).
 */
object Builtins {

    fun apply(name: String, args: List<Any?>): Any? {
        return when (name) {
            // Aggregates
            "Count" -> (args.getOrNull(0) as? List<*>)?.size ?: 0
            "Sum" -> (args.getOrNull(0) as? List<Number>)?.sumOf { it.toDouble() } ?: 0.0
            "Avg" -> {
                val xs = (args.getOrNull(0) as? List<Number>) ?: return null
                if (xs.isEmpty()) null else xs.sumOf { it.toDouble() } / xs.size
            }
            "Min" -> (args.getOrNull(0) as? List<Number>)?.minOfOrNull { it.toDouble() }
            "Max" -> (args.getOrNull(0) as? List<Number>)?.maxOfOrNull { it.toDouble() }
            "First" -> (args.getOrNull(0) as? List<*>)?.firstOrNull()
            "Last" -> (args.getOrNull(0) as? List<*>)?.lastOrNull()

            // Filter / sort / transform
            "Filter" -> filterList(
                args.getOrNull(0) as? List<*>,
                args.getOrNull(1)?.toString(),
                args.getOrNull(2)?.toString() ?: "==",
                args.getOrNull(3)
            )
            "Sort" -> sortList(
                args.getOrNull(0) as? List<*>,
                args.getOrNull(1)?.toString(),
                args.getOrNull(2)?.toString() ?: "asc"
            )
            "Map" -> mapList(
                args.getOrNull(0) as? List<*>,
                args.getOrNull(1)?.toString()
            )
            "Reduce" -> reduceList(
                args.getOrNull(0) as? List<*>,
                args.getOrNull(1)?.toString(),
                args.getOrNull(2)
            )
            "GroupBy" -> groupByList(
                args.getOrNull(0) as? List<*>,
                args.getOrNull(1)?.toString()
            )

            // Slicing / joining
            "Slice" -> sliceList(
                args.getOrNull(0) as? List<*>,
                (args.getOrNull(1) as? Number)?.toInt() ?: 0,
                (args.getOrNull(2) as? Number)?.toInt() ?: Int.MAX_VALUE
            )
            "Concat" -> (listOfNotNull(args.getOrNull(0)) +
                    listOfNotNull(args.getOrNull(1)) +
                    (args.getOrNull(2) as? List<*> ?: emptyList<Any?>()))
                .filterIsInstance<List<*>>().flatten()
            "Join" -> (args.getOrNull(0) as? List<*>)?.joinToString(args.getOrNull(1)?.toString() ?: ",") { it?.toString() ?: "" }
            "Split" -> splitString(
                args.getOrNull(0) as? String,
                args.getOrNull(1)?.toString() ?: ","
            )

            // Math
            "Round" -> {
                val n = (args.getOrNull(0) as? Number)?.toDouble() ?: return null
                val digits = (args.getOrNull(1) as? Number)?.toInt() ?: 0
                val k = Math.pow(10.0, digits.toDouble())
                Math.round(n * k) / k
            }
            "Abs" -> (args.getOrNull(0) as? Number)?.toDouble()?.let { Math.abs(it) }
            "Floor" -> (args.getOrNull(0) as? Number)?.toDouble()?.let { Math.floor(it) }
            "Ceil" -> (args.getOrNull(0) as? Number)?.toDouble()?.let { Math.ceil(it) }

            // Null safety
            "Coalesce" -> coalesce(args)
            "IfNull" -> args.getOrNull(0) ?: args.getOrNull(1)

            // Dates / time
            "Now" -> System.currentTimeMillis()
            "Date" -> {
                val ts = (args.getOrNull(0) as? Number)?.toLong() ?: System.currentTimeMillis()
                java.util.Date(ts)
            }
            "Today" -> {
                // Returns YYYY-MM-DD string in the device's local timezone.
                val ts = (args.getOrNull(0) as? Number)?.toLong() ?: System.currentTimeMillis()
                val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                fmt.timeZone = java.util.TimeZone.getDefault()
                fmt.format(java.util.Date(ts))
            }
            "FormatDate" -> formatDate(
                args.getOrNull(0),
                args.getOrNull(1)?.toString() ?: "yyyy-MM-dd HH:mm"
            )

            // Iteration — produces a list of evaluated templates. The renderer
            // walks each item and dispatches to the appropriate component via the
            // existing recursive RenderAny pipeline.
            "Each" -> args.getOrNull(0) // Placeholder; the real iteration happens in the renderer.

            else -> null
        }
    }

    private fun splitString(source: String?, separator: String): List<String> {
        if (source == null) return emptyList()
        return source.split(separator)
    }

    // ─── Helpers ───────────────────────────────────────────────────────────

    private fun filterList(arr: List<*>?, field: String?, op: String, v: Any?): List<Any?>? {
        if (arr == null) return null
        if (field == null) return arr
        return arr.filter { item ->
            val cell = when (item) {
                is Map<*, *> -> item[field]
                else -> null
            }
            compareOp(op, cell, v)
        }
    }

    private fun compareOp(op: String, cell: Any?, v: Any?): Boolean = when (op) {
        "==" -> cell == v
        "!=" -> cell != v
        ">" -> compareNum(cell, v) { a, b -> a > b }
        "<" -> compareNum(cell, v) { a, b -> a < b }
        ">=" -> compareNum(cell, v) { a, b -> a >= b }
        "<=" -> compareNum(cell, v) { a, b -> a <= b }
        "contains" -> cell?.toString()?.contains(v?.toString() ?: "") == true
        "startsWith" -> cell?.toString()?.startsWith(v?.toString() ?: "") == true
        "endsWith" -> cell?.toString()?.endsWith(v?.toString() ?: "") == true
        else -> true
    }

    private fun compareNum(a: Any?, b: Any?, cmp: (Double, Double) -> Boolean): Boolean {
        val x = (a as? Number)?.toDouble() ?: return false
        val y = (b as? Number)?.toDouble() ?: return false
        return cmp(x, y)
    }

    private fun sortList(arr: List<*>?, field: String?, dir: String): List<Any?>? {
        if (arr == null) return null
        if (field == null) return arr
        val sorted = arr.sortedWith(compareBy { (itAsMap(it)[field] as? Number)?.toDouble() ?: Double.NaN })
        return if (dir == "desc") sorted.reversed() else sorted
    }

    private fun mapList(arr: List<*>?, field: String?): List<Any?>? {
        if (arr == null || field == null) return null
        return arr.mapNotNull { itAsMap(it)[field] }
    }

    private fun reduceList(arr: List<*>?, field: String?, initial: Any?): Any? {
        if (arr == null) return initial
        var acc = initial
        for (item in arr) {
            val v = itAsMap(item)[field ?: ""] ?: continue
            if (acc == null) { acc = v; continue }
            acc = when {
                acc is Number && v is Number -> acc.toDouble() + v.toDouble()
                else -> acc.toString() + v.toString()
            }
        }
        return acc
    }

    private fun groupByList(arr: List<*>?, field: String?): Map<Any?, List<Any?>>? {
        if (arr == null || field == null) return null
        val out = LinkedHashMap<Any?, List<Any?>>()
        for (item in arr) {
            val key = itAsMap(item)[field]
            out.getOrPut(key) { mutableListOf() }.toMutableList().also { l ->
                (l as MutableList).add(item)
            }
        }
        return out
    }

    private fun sliceList(arr: List<*>?, start: Int, end: Int): List<Any?>? {
        if (arr == null) return null
        val s = start.coerceAtLeast(0)
        val e = end.coerceAtMost(arr.size).coerceAtLeast(s)
        return arr.subList(s, e)
    }

    private fun coalesce(args: List<Any?>): Any? {
        for (a in args) if (a != null) return a
        return null
    }

    private fun formatDate(value: Any?, pattern: String): String? {
        val ts = when (value) {
            is Number -> value.toLong()
            is String -> value.toLongOrNull() ?: return value
            else -> System.currentTimeMillis()
        }
        return try {
            val fmt = java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault())
            fmt.timeZone = java.util.TimeZone.getDefault()
            fmt.format(java.util.Date(ts))
        } catch (_: Throwable) {
            null
        }
    }

    private fun itAsMap(item: Any?): Map<*, *> = when (item) {
        is Map<*, *> -> item
        else -> emptyMap<Any?, Any?>()
    }
}
