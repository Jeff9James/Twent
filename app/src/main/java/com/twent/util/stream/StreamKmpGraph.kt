package com.twent.util.stream

interface KmpCondition {
    fun matches(c: Char): Boolean

    fun getDescription(): String

    operator fun plus(other: KmpCondition): KmpCondition = OrCondition(listOf(this, other))

    operator fun times(other: KmpCondition): KmpCondition = AndCondition(listOf(this, other))

    operator fun not(): KmpCondition = NotCondition(this)

    fun toRegexPattern(): String = "." // defaultactuallynow，class
}

class CharCondition(private val expectedChar: Char) : KmpCondition {
    override fun matches(c: Char): Boolean = c == expectedChar
    override fun getDescription(): String = "'$expectedChar'"
    override fun toRegexPattern(): String =
            expectedChar.toString().let {
                if (it in ".*+?^\${}()|[]\\") "\\" + it else it
            }
}

class CharRangeCondition(private val from: Char, private val to: Char) : KmpCondition {
    override fun matches(c: Char): Boolean = c in from..to
    override fun getDescription(): String = "[$from-$to]"
    override fun toRegexPattern(): String = "[$from-$to]"
}

class CharSetCondition(private val charSet: Set<Char>) : KmpCondition {
    constructor(vararg chars: Char) : this(chars.toSet())

    override fun matches(c: Char): Boolean = c in charSet
    override fun getDescription(): String = "[${charSet.joinToString("")}]"
    override fun toRegexPattern(): String {
        val escapedChars =
                charSet.joinToString("") {
                    if (it in ".*+?^\${}()|[]\\") "\\" + it else it.toString()
                }
        return "[$escapedChars]"
    }
}

class NotCondition(private val condition: KmpCondition) : KmpCondition {
    override fun matches(c: Char): Boolean = !condition.matches(c)
    override fun getDescription(): String = "not(${condition.getDescription()})"
    override fun toRegexPattern(): String {
        if (condition is CharCondition ||
                        condition is CharSetCondition ||
                        condition is CharRangeCondition
        ) {
            val innerPattern = condition.toRegexPattern()
            if (innerPattern.startsWith("[") && innerPattern.endsWith("]")) {
                return "[^${innerPattern.substring(1, innerPattern.length - 1)}]"
            }
        }
        return "(?!${condition.toRegexPattern()})."
    }
}

class OrCondition(private val conditions: List<KmpCondition>) : KmpCondition {
    constructor(vararg conditions: KmpCondition) : this(conditions.toList())

    override fun matches(c: Char): Boolean = conditions.any { it.matches(c) }
    override fun getDescription(): String =
            "(${conditions.joinToString(" OR ") { it.getDescription() }})"
    override fun toRegexPattern(): String =
            conditions.joinToString("|") { it.toRegexPattern() }.let { "(?:$it)" }
}

class AndCondition(private val conditions: List<KmpCondition>) : KmpCondition {
    constructor(vararg conditions: KmpCondition) : this(conditions.toList())

    override fun matches(c: Char): Boolean = conditions.all { it.matches(c) }
    override fun getDescription(): String =
            "(${conditions.joinToString(" AND ") { it.getDescription() }})"
    override fun toRegexPattern(): String =
            conditions.joinToString("") { "(?=${it.toRegexPattern()})" } + "."
}

class PredicateCondition(
        private val description: String,
        private val predicate: (Char) -> Boolean
) : KmpCondition {
    override fun matches(c: Char): Boolean = predicate(c)
    override fun getDescription(): String = description
    override fun toRegexPattern(): String {
        return when (description) {
            "digit" -> "\\d"
            "not digit" -> "\\D"
            "letter" -> "[a-zA-Z]"
            "whitespace" -> "\\s"
            "not whitespace" -> "\\S"
            "letterOrDigit" -> "\\w"
            "not letterOrDigit" -> "\\W"
            "any" -> "."
            else -> "." // defaults to
        }
    }
}

internal class GreedyStarCondition(val condition: KmpCondition) : KmpCondition {
    override fun matches(c: Char): Boolean = condition.matches(c)
    override fun getDescription(): String = "greedy*(${condition.getDescription()})"
    override fun toRegexPattern(): String = "(${condition.toRegexPattern()})*"
}

/** A private marker condition used by the builder to handle capturing groups. */
internal class GroupCondition(val groupId: Int, val conditions: List<KmpCondition>) : KmpCondition {
    override fun matches(c: Char): Boolean =
            throw UnsupportedOperationException(
                    "GroupCondition is a builder marker and should not be matched directly."
            )

    override fun getDescription(): String = "GROUP($groupId)"
    override fun toRegexPattern(): String =
            "(${conditions.joinToString("") { it.toRegexPattern() }})"

    fun getAllGroupIds(): List<Int> {
        val ids = mutableListOf(groupId)
        conditions.forEach {
            if (it is GroupCondition) {
                ids.addAll(it.getAllGroupIds())
            }
        }
        return ids
    }
}

class KmpNode(
        val id: Int,
        val depth: Int, // The non-looping depth from the start node, used for match length
        // calculation.
        var isFinal: Boolean = false
) {
    private val transitions = mutableMapOf<KmpCondition, KmpNode>()
    var failureNode: KmpNode? = null

    fun addTransition(condition: KmpCondition, targetNode: KmpNode) {
        transitions[condition] = targetNode
    }

    fun getNextNode(c: Char): KmpNode? {
        for ((condition, node) in transitions) {
            if (condition.matches(c)) {
                return node
            }
        }
        return null
    }

    fun getTransitions(): Map<KmpCondition, KmpNode> = transitions
}

interface KmpNodeChangeListener {
    /**
     */
    fun onNodeChanged(previousNode: KmpNode, currentNode: KmpNode, triggeredChar: Char)
}

class StreamKmpGraph {
    private val TAG = "StreamKmpGraph"
    private val nodes = mutableListOf<KmpNode>()
    private var currentNode: KmpNode
    private val startNode: KmpNode
    private val nodeChangeListeners = mutableListOf<KmpNodeChangeListener>()
    private val characterStreamBuffer = StringBuilder()
    private var currentMatchLength = 0
    var pattern: KmpPattern? = null

    init {
        startNode = createNode(0)
        currentNode = startNode
    }

    fun addNodeChangeListener(listener: KmpNodeChangeListener) {
        nodeChangeListeners.add(listener)
    }

    fun removeNodeChangeListener(listener: KmpNodeChangeListener) {
        nodeChangeListeners.remove(listener)
    }

    private fun notifyNodeChanged(
            previousNode: KmpNode,
            currentNode: KmpNode,
            triggeredChar: Char
    ) {
        nodeChangeListeners.forEach { listener ->
            listener.onNodeChanged(previousNode, currentNode, triggeredChar)
        }
    }

    /** ingraphmediumcreatenewnode */
    fun createNode(depth: Int, isFinal: Boolean = false): KmpNode {
        val node = KmpNode(nodes.size, depth, isFinal)
        nodes.add(node)
        return node
    }

    fun addTransition(fromNode: KmpNode, toNode: KmpNode, condition: KmpCondition) {
        fromNode.addTransition(condition, toNode)
    }

    fun setFailure(node: KmpNode, failureNode: KmpNode) {
        node.failureNode = failureNode
    }

    fun processChar(c: Char): StreamKmpMatchResult {
        characterStreamBuffer.append(c)
        var nextNode = currentNode.getNextNode(c)
        val previousNode = currentNode

        if (nextNode != null) {
            // Simple transition, advance match length
            currentMatchLength++
        } else {
            // --- Failure Path ---
            // Perform the failure jump to find a shorter prefix to continue from.
            var searchNode = currentNode.failureNode
            while (searchNode != null) {
                nextNode = searchNode.getNextNode(c)
                if (nextNode != null) {
                    // Found a fallback transition. Adjust match length.
                    currentMatchLength = searchNode.depth + 1
                    break
                }
                if (searchNode == startNode) break
                searchNode = searchNode.failureNode
            }

            // If still no match after checking all failure links, try from the very start.
            if (nextNode == null) {
                nextNode = startNode.getNextNode(c)
                currentMatchLength = if (nextNode != null) 1 else 0
            }
        }

        currentNode = nextNode ?: startNode

        if (currentNode.isFinal) {
            return performRegexMatchingIfNeeded(true)
        }

        return if (currentNode == startNode && currentMatchLength == 0) {
            StreamKmpMatchResult.NoMatch
        } else {
            StreamKmpMatchResult.InProgress
        }
    }

    private fun performRegexMatchingIfNeeded(isFullMatch: Boolean): StreamKmpMatchResult {
        val patternObj = this.pattern ?: return StreamKmpMatchResult.Match(emptyMap(), isFullMatch)

        val regexPattern = patternObj.toRegexPattern()
        val text = characterStreamBuffer.toString()

        try {
            val regex = Regex(regexPattern)
            val matchResult = regex.find(text)

            if (matchResult != null) {
                val groups = mutableMapOf<Int, String>()

                patternObj.groupIds.forEachIndexed { index, groupId ->
                    val groupValue = matchResult.groupValues.getOrNull(index + 1)
                    if (groupValue != null) {
                        groups[groupId] = groupValue
                    }
                }

                return StreamKmpMatchResult.Match(groups, isFullMatch)
            }
        } catch (e: Exception) {
        }

        return StreamKmpMatchResult.Match(emptyMap(), isFullMatch)
    }

    fun processText(text: String): List<Int> {
        reset() // Always start a full text scan from a clean state.
        val matchPositions = mutableListOf<Int>()

        text.forEachIndexed { index, c ->
            val result = processChar(c)
            if (result is StreamKmpMatchResult.Match && result.isFullMatch) {
                matchPositions.add(index + 1)
                // Do NOT reset here. KMP's failure function handles finding the next match.
            }
        }

        return matchPositions
    }

    fun reset() {
        currentNode = startNode
        characterStreamBuffer.clear()
        currentMatchLength = 0
    }

    /** getcurrentstatenode */
    fun getCurrentNode(): KmpNode = currentNode

    fun getStartNode(): KmpNode = startNode

    fun getNodes(): List<KmpNode> = nodes.toList()

    /**
     *
     */
    fun findMatches(text: String): List<String> {
        val matches = mutableListOf<String>()
        var currentMatchLength = 0
        var lastMatchEnd = -1
        reset()

        text.forEachIndexed { index, c ->
            var nextNode: KmpNode? = currentNode.getNextNode(c)

            if (nextNode != null) {
                if (currentNode == nextNode) { // Self-loop for greedy star
                    currentMatchLength++
                } else {
                    currentMatchLength++
                }
            } else {
                var searchNode = currentNode.failureNode
                while (searchNode != null) {
                    nextNode = searchNode.getNextNode(c)
                    if (nextNode != null) {
                        currentMatchLength = searchNode.depth + 1
                        break
                    }
                    if (searchNode == startNode) break
                    searchNode = searchNode.failureNode
                }

                if (nextNode == null) {
                    nextNode = startNode.getNextNode(c)
                    if (nextNode != null) {
                        currentMatchLength = 1
                    } else {
                        nextNode = startNode
                        currentMatchLength = 0
                    }
                }
            }
            currentNode = nextNode!!

            if (currentNode.isFinal) {
                val startIndex = index - currentMatchLength + 1
                if (startIndex > lastMatchEnd) {
                    matches.add(text.substring(startIndex, index + 1))
                    lastMatchEnd = index
                }
            }
        }
        return matches
    }
}

class StreamKmpGraphBuilder {
    fun build(pattern: KmpPattern): StreamKmpGraph {
        val graph = StreamKmpGraph()
        graph.pattern = pattern // savemodewithbackused forcorrect

        val finalNode = buildRecursive(graph, graph.getStartNode(), pattern.conditions, 0).first
        finalNode.isFinal = true
        setupFailureTransitions(graph)
        return graph
    }

    private fun buildRecursive(
            graph: StreamKmpGraph,
            startNode: KmpNode,
            conditions: List<KmpCondition>,
            depth: Int
    ): Pair<KmpNode, Int> {
        var currentNode = startNode
        var currentDepth = depth

        conditions.forEachIndexed { index, condition ->
            when (condition) {
                is GroupCondition -> {
                    val groupConditions = condition.conditions
                    if (groupConditions.isEmpty()) {
                        return@forEachIndexed
                    }

                    val (lastNodeInGroup, finalGroupDepth) =
                            buildRecursive(graph, currentNode, groupConditions, currentDepth)

                    currentNode = lastNodeInGroup
                    currentDepth = finalGroupDepth
                }
                is GreedyStarCondition -> {
                    val nextCondition = conditions.getOrNull(index + 1)
                    val loopCondition =
                            if (nextCondition != null) {
                                AndCondition(condition.condition, NotCondition(nextCondition))
                            } else {
                                condition.condition
                            }
                    graph.addTransition(currentNode, currentNode, loopCondition)
                }
                else -> { // itemitem
                    currentDepth++
                    val nextNode = graph.createNode(currentDepth, false)
                    graph.addTransition(currentNode, nextNode, condition)
                    currentNode = nextNode
                }
            }
        }
        return currentNode to currentDepth
    }

    private fun setupFailureTransitions(graph: StreamKmpGraph) {
        val nodes = graph.getNodes()
        val startNode = graph.getStartNode()

        for (node in nodes) {
            if (node != startNode) {
                graph.setFailure(node, startNode)
            }
        }

        graph.setFailure(startNode, startNode)
    }
}

class KmpPattern {
    val conditions = mutableListOf<KmpCondition>()
    val groupIds = mutableListOf<Int>() // tracemodemediumID，per

    private fun add(condition: KmpCondition, isTopLevel: Boolean = false) {
        conditions.add(condition)
        if (isTopLevel && condition is GroupCondition) {
            groupIds.addAll(condition.getAllGroupIds())
        }
    }

    fun add(condition: KmpCondition) {
        add(condition, true)
    }

    fun group(id: Int, builder: KmpPattern.() -> Unit) {
        val subPattern = kmpPattern(builder)
        add(GroupCondition(id, subPattern.conditions), true)
    }

    fun toRegexPattern(): String {
        return conditions.joinToString("") { it.toRegexPattern() }
    }

    fun char(c: Char) {
        add(CharCondition(c))
    }

    fun charIgnoreCase(c: Char) {
        add(CharCondition(c.lowercaseChar()) + CharCondition(c.uppercaseChar()))
    }

    fun range(from: Char, to: Char) {
        add(CharRangeCondition(from, to))
    }

    fun anyOf(vararg chars: Char) {
        add(CharSetCondition(*chars))
    }

    fun notChar(c: Char) {
        add(NotCondition(CharCondition(c)))
    }

    fun noneOf(vararg chars: Char) {
        add(NotCondition(CharSetCondition(*chars)))
    }

    fun notInRange(from: Char, to: Char) {
        add(NotCondition(CharRangeCondition(from, to)))
    }

    fun predicate(description: String, predicate: (Char) -> Boolean) {
        add(PredicateCondition(description, predicate))
    }

    fun digit() {
        add(PredicateCondition("digit") { it.isDigit() })
    }

    fun notDigit() {
        add(NotCondition(PredicateCondition("digit") { it.isDigit() }))
    }

    fun letter() {
        add(PredicateCondition("letter") { it.isLetter() })
    }

    fun notLetter() {
        add(NotCondition(PredicateCondition("letter") { it.isLetter() }))
    }

    fun letterOrDigit() {
        add(PredicateCondition("letterOrDigit") { it.isLetterOrDigit() })
    }

    fun notLetterOrDigit() {
        add(NotCondition(PredicateCondition("letterOrDigit") { it.isLetterOrDigit() }))
    }

    fun whitespace() {
        add(PredicateCondition("whitespace") { it.isWhitespace() })
    }

    fun notWhitespace() {
        add(NotCondition(PredicateCondition("whitespace") { it.isWhitespace() }))
    }

    fun any() {
        add(PredicateCondition("any") { true })
    }

    /**
     * Adds a literal string to the pattern by converting each character into a CharCondition.
     * @param sequence The string to be matched literally.
     */
    fun literal(sequence: CharSequence) {
        for (c in sequence) {
            char(c)
        }
    }

    /**
     */
    fun greedyStar(conditionBuilder: KmpPattern.() -> Unit) {
        val subPattern = kmpPattern(conditionBuilder)
        // We assume the builder produces a single, primary condition for the star.
        // If multiple are produced, we OR them together.
        require(subPattern.conditions.isNotEmpty()) { "greedyStar condition cannot be empty." }
        val condition =
                if (subPattern.conditions.size == 1) {
                    subPattern.conditions.first()
                } else {
                    OrCondition(subPattern.conditions)
                }
        add(GreedyStarCondition(condition))
    }

    /**
     */
    fun repeat(count: Int, builder: KmpPattern.() -> Unit) {
        require(count >= 0) { "Repeat count must be non-negative." }
        if (count == 0) return
        val subPattern = kmpPattern(builder)
        for (i in 1..count) {
            conditions.addAll(subPattern.conditions)
        }
    }

    fun not(condition: KmpCondition) {
        add(NotCondition(condition))
    }
}

operator fun Char.unaryPlus(): KmpCondition = CharCondition(this)

val DIGITS: KmpCondition = PredicateCondition("DIGITS") { it.isDigit() }
val LETTERS: KmpCondition = PredicateCondition("LETTERS") { it.isLetter() }
val ALPHANUMERIC: KmpCondition = PredicateCondition("ALPHANUMERIC") { it.isLetterOrDigit() }
val WHITESPACE: KmpCondition = PredicateCondition("WHITESPACE") { it.isWhitespace() }
val ANY_CHAR: KmpCondition = PredicateCondition("ANY") { true }

val NOT_DIGITS: KmpCondition = NotCondition(DIGITS)
val NOT_LETTERS: KmpCondition = NotCondition(LETTERS)
val NOT_ALPHANUMERIC: KmpCondition = NotCondition(ALPHANUMERIC)
val NOT_WHITESPACE: KmpCondition = NotCondition(WHITESPACE)

infix fun Char.or(other: Char): KmpCondition = CharCondition(this) + CharCondition(other)

infix fun Char.to(other: Char): KmpCondition = CharRangeCondition(this, other)

fun chars(vararg chars: Char): KmpCondition = CharSetCondition(*chars)

fun notChars(vararg chars: Char): KmpCondition = NotCondition(CharSetCondition(*chars))

fun notInRange(from: Char, to: Char): KmpCondition = NotCondition(CharRangeCondition(from, to))

fun not(condition: KmpCondition): KmpCondition = NotCondition(condition)

// DSLbuilder
fun kmpPattern(init: KmpPattern.() -> Unit): KmpPattern {
    val pattern = KmpPattern()
    pattern.init()
    return pattern
}

// e.g.：+('a' or 'A'), 'a'..'z', chars('a', 'e', 'i', 'o', 'u')
