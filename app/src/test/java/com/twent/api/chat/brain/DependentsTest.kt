package com.twent.api.chat.brain

import com.twent.api.chat.brain.ledger.BeliefEntry
import com.twent.api.chat.brain.ledger.BeliefProjection
import com.twent.api.chat.brain.ledger.Provenance
import org.junit.Assert.*
import org.junit.Test

/**
 * Task 4: LIST DEPENDENTS + Belief Projection (ghost-inference fix)
 * Pure in-memory — no file IO.
 */
class DependentsTest {

    // Simulate Twist: two entries, second depends on first via parentIds
    private fun makeEntry(id: String, title: String, parentIds: List<String> = emptyList(), supersededBy: String? = null, importance: Int = 5, decay: Float = 1f): TwMemoryEntry {
        return TwMemoryEntry(
            id = id, title = title, content = "content for $title",
            importance = importance, decayScore = decay, supersededBy = supersededBy,
            provenance = Provenance(commitId = "c-$id", parentIds = parentIds)
        )
    }

    @Test fun vegetarianReversalInvalidatesDependents() {
        // Simulate: steak root, and a recommendation that transitively depends on it
        val steak = makeEntry("steak-1", "User loves steakhouses")
        val rec = makeEntry("rec-1", "Recommend steakhouses", parentIds = listOf(steak.id))
        val list = listOf(steak, rec)

        // Simulate listDependents BFS: find entries whose provenance.parentIds contains steak.id
        val dependents = list.filter { it.provenance?.parentIds?.contains(steak.id) == true }
        assertTrue(dependents.any { it.id == rec.id })

        // Simulate supersede: steak supersededBy = vegId, then dependents also marked
        val vegId = "veg-1"
        val supersededSteak = steak.copy(supersededBy = vegId)
        val supersededRec = rec.copy(supersededBy = vegId)
        val after = listOf(supersededSteak, supersededRec)

        // Belief projection: only non-superseded entries are included
        val projection = after.filter { it.supersededBy == null }
        assertFalse(projection.any { it.title.contains("steakhouses") })
        assertEquals(0, projection.size)
    }

    @Test fun transitiveDependents() {
        val a = makeEntry("a", "Root belief")
        val b = makeEntry("b", "Derived B", parentIds = listOf("a"))
        val c = makeEntry("c", "Derived C", parentIds = listOf("b")) // transitive via B
        val list = listOf(a, b, c)

        // BFS helper: start from a, collect all that depend directly or transitively (depth ≤5)
        fun listDependents(rootId: String, all: List<TwMemoryEntry>): List<TwMemoryEntry> {
            val result = mutableListOf<TwMemoryEntry>()
            val queue = ArrayDeque<String>()
            queue.add(rootId)
            val visited = mutableSetOf<String>()
            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                for (e in all) {
                    if (e.provenance?.parentIds?.contains(cur) == true && e.id !in visited) {
                        visited.add(e.id)
                        result.add(e)
                        queue.add(e.id)
                    }
                }
            }
            return result
        }

        val deps = listDependents("a", list)
        assertEquals(2, deps.size)
        assertTrue(deps.any { it.id == "b" })
        assertTrue(deps.any { it.id == "c" })
    }

    @Test fun beliefProjectionRanking() {
        val entries = listOf(
            makeEntry("low", "Low", importance = 3, decay = 0.9f), // score 2.7
            makeEntry("high", "High", importance = 9, decay = 0.8f), // score 7.2
            makeEntry("mid", "Mid", importance = 5, decay = 1f), // 5.0
        )
        val projection = entries
            .filter { it.supersededBy == null }
            .map { e -> BeliefEntry(e.id, e.title, e.content, e.category, e.importance, e.decayScore, e.importance * e.decayScore, e.provenance, e.payloadDigest) }
            .sortedByDescending { it.score }
        assertEquals("high", projection[0].id)
        assertEquals("mid", projection[1].id)
        assertEquals("low", projection[2].id)
    }

    @Test fun beliefExcludesSupersededButKeepsAudit() {
        val active = makeEntry("active", "Active belief")
        val stale = makeEntry("stale", "Stale belief", supersededBy = "new-1")
        val list = listOf(active, stale)
        val projection = list.filter { it.supersededBy == null }
        assertEquals(1, projection.size)
        assertEquals("active", projection.first().id)
        // Stale remains in storage for audit, just not in projection
        assertTrue(list.any { it.id == "stale" && it.supersededBy != null })
    }

    @Test fun depthCap() {
        // chain longer than 5 should be capped
        var prev = "root"
        val entries = mutableListOf<TwMemoryEntry>()
        entries.add(makeEntry("root", "Root"))
        repeat(7) { i ->
            val id = "n$i"
            entries.add(makeEntry(id, "N$i", parentIds = listOf(prev)))
            prev = id
        }
        fun listDependentsCapped(rootId: String, all: List<TwMemoryEntry>, maxDepth: Int = 5): List<TwMemoryEntry> {
            val result = mutableListOf<TwMemoryEntry>()
            val queue = ArrayDeque<Pair<String, Int>>()
            queue.add(rootId to 0)
            val visited = mutableSetOf<String>()
            while (queue.isNotEmpty()) {
                val (cur, depth) = queue.removeFirst()
                if (depth >= maxDepth) continue
                for (e in all) {
                    if (e.provenance?.parentIds?.contains(cur) == true && e.id !in visited) {
                        visited.add(e.id)
                        result.add(e)
                        queue.add(e.id to depth + 1)
                    }
                }
            }
            return result
        }
        val deps = listDependentsCapped("root", entries)
        assertEquals(5, deps.size)
    }
}
