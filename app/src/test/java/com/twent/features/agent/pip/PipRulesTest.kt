package com.twent.features.agent.pip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules that decide what the agent may send. They are pure, so they are
 * tested here rather than on a device: a wrong answer in this file is the
 * agent buying something or sending a message the user did not approve.
 */
class PipRulesTest {

    private val bounds = PipBounds(10, 20, 210, 120)

    @Test
    fun `bookkeeping and the end of the run are not gated`() {
        assertTrue(PipActions.isSilent("task_complete"))
        assertTrue(PipActions.isSilent("ask_user"))
        assertTrue(PipActions.isSilent("set_plan"))
        assertTrue(PipActions.isSilent("wait"))
        assertFalse(PipActions.isSilent("tap"))
        assertFalse(PipActions.isSilent("type"))
    }

    @Test
    fun `only index-addressed tools care which app is in front`() {
        assertTrue(PipActions.targetsElement("tap"))
        assertTrue(PipActions.targetsElement("type"))
        assertTrue(PipActions.targetsElement("tap_ocr"))
        // Launching is how the app changes on purpose; it must not be blocked.
        assertFalse(PipActions.targetsElement("open_app"))
        assertFalse(PipActions.targetsElement("back"))
        assertFalse(PipActions.targetsElement("wait"))
    }

    @Test
    fun `an ordinary tap is a quick action`() {
        val preview = PipActions.preview("tap", 3, "Search", null, null, "Chrome", bounds)
        assertEquals(PipRisk.QUICK, preview.risk)
        assertEquals("Tap “Search”", preview.title)
        assertFalse(PipGate.needsUser(preview, quickNavigation = true))
    }

    @Test
    fun `turning quick navigation off reviews every action`() {
        val preview = PipActions.preview("tap", 3, "Search", null, null, "Chrome", bounds)
        assertTrue(PipGate.needsUser(preview, quickNavigation = false))
    }

    @Test
    fun `typing is reviewed`() {
        val preview = PipActions.preview("type", 2, "Title", "orchids", null, "Notes", bounds)
        assertEquals(PipRisk.REVIEW, preview.risk)
        assertEquals("Type “orchids” into “Title”", preview.title)
        assertTrue(PipGate.needsUser(preview, quickNavigation = true))
    }

    @Test
    fun `a submit says it will press enter`() {
        val preview = PipActions.preview("type", 2, "Search", "orchids", null, "Files", bounds, submit = true)
        assertEquals("Type “orchids” into “Search” and press Enter", preview.title)
        // A search submit and a chat send are the same gesture, so this stays a
        // review step rather than an automatic one.
        assertEquals(PipRisk.REVIEW, preview.risk)
    }

    @Test
    fun `a purchase is never the agent's decision`() {
        val preview = PipActions.preview("tap", 9, "Buy now", null, null, "Shop", bounds)
        assertEquals(PipRisk.USER_ONLY, preview.risk)
        // Even with an approval in hand, the gate refuses it.
        assertEquals(
            PipApproval.USER_ONLY,
            PipGate.resolve(preview, approved = true, skipped = false, startedAt = 0, now = 10, signatureNow = preview.signature),
        )
        assertTrue(PipGate.note(preview, PipApproval.USER_ONLY)!!.startsWith("STOPPED"))
    }

    @Test
    fun `a send is refused when it is typed rather than tapped`() {
        val preview = PipActions.preview("type", 4, "Message", "send it to everyone", null, "Chat", bounds)
        assertEquals(PipRisk.USER_ONLY, preview.risk)
    }

    @Test
    fun `an unknown tool is reviewed rather than trusted`() {
        val preview = PipActions.preview("some_new_tool", null, null, null, null, null, null)
        assertEquals(PipRisk.REVIEW, preview.risk)
    }

    @Test
    fun `an approval expires`() {
        val preview = PipActions.preview("type", 2, "Title", "orchids", null, "Notes", bounds)
        assertEquals(
            PipApproval.EXPIRED,
            PipGate.resolve(preview, true, false, startedAt = 0, now = PipGate.LIFETIME_MS, signatureNow = preview.signature),
        )
        assertEquals(
            PipApproval.ALLOWED,
            PipGate.resolve(preview, true, false, startedAt = 0, now = PipGate.LIFETIME_MS - 1, signatureNow = preview.signature),
        )
    }

    @Test
    fun `a moved target voids the approval`() {
        val preview = PipActions.preview("tap", 3, "Search", null, null, "Chrome", bounds)
        assertEquals(
            PipApproval.CHANGED,
            PipGate.resolve(preview, true, false, startedAt = 0, now = 10, signatureNow = "moved:0,0,40,40"),
        )
    }

    @Test
    fun `a skip is not an approval`() {
        val preview = PipActions.preview("type", 2, "Title", "orchids", null, "Notes", bounds)
        assertEquals(
            PipApproval.SKIPPED,
            PipGate.resolve(preview, true, true, startedAt = 0, now = 10, signatureNow = preview.signature),
        )
    }

    @Test
    fun `an allowed action has nothing to tell the model`() {
        val preview = PipActions.preview("tap", 3, "Search", null, null, "Chrome", bounds)
        assertNull(PipGate.note(preview, PipApproval.ALLOWED))
    }

    @Test
    fun `a changed screen verifies and a still screen does not`() {
        val before = PipScreen.of("com.android.chrome", 1, "home")
        assertEquals(
            PipVerdict.VERIFIED,
            PipVerifier.verdict(before, PipScreen.of("com.android.chrome", 2, "home")),
        )
        assertEquals(
            PipVerdict.NO_CHANGE,
            PipVerifier.verdict(before, PipScreen.of("com.android.chrome", 1, "home")),
        )
    }

    @Test
    fun `another app taking over is never a success`() {
        val before = PipScreen.of("com.android.chrome", 1, "home")
        val after = PipScreen.of("com.whatsapp", 2, "chat")
        assertEquals(PipVerdict.LEFT_APP, PipVerifier.verdict(before, after))
        assertTrue(PipVerifier.note(PipVerdict.LEFT_APP, after, "tap")!!.contains("com.whatsapp"))
    }

    @Test
    fun `waiting is allowed to change nothing`() {
        val before = PipScreen.of("com.android.chrome", 1, "home")
        assertNull(PipVerifier.note(PipVerdict.NO_CHANGE, before, "wait"))
        assertTrue(PipVerifier.note(PipVerdict.NO_CHANGE, before, "tap") != null)
    }
}
