package ir.shahi.callnotes.core

import ir.shahi.callnotes.core.CallDirection.INCOMING
import ir.shahi.callnotes.core.CallDirection.MISSED
import ir.shahi.callnotes.core.CallDirection.OUTGOING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class CallbacksTest {

    private val ali = "+989121234567"
    private val rules = CallbackRules()

    private fun missed(at: Long, waiting: Boolean = false, phone: String = ali) =
        CallFact(phone, MISSED, at, 0, waiting)

    /** Applies calls in order to an in-memory list item, like the app does. */
    private class Simulation(val rules: CallbackRules) {
        var open: OpenCallback? = null
        var kind: CallbackKind? = null
        val closed = mutableListOf<CloseReason>()

        fun apply(call: CallFact) {
            when (val d = CallbackLogic.decide(open, call, rules)) {
                is CallbackDecision.Open -> { open = OpenCallback(1, call.startTime); kind = d.kind }
                is CallbackDecision.Increment -> { open = OpenCallback(open!!.missedCount + 1, call.startTime); kind = d.kind }
                is CallbackDecision.Close -> { open = null; closed += d.reason }
                CallbackDecision.None -> Unit
            }
        }
    }

    @Test
    fun `a missed call opens an item`() {
        assertEquals(CallbackDecision.Open(CallbackKind.MISSED), CallbackLogic.decide(null, missed(1000), rules))
    }

    @Test
    fun `an unanswered waiting call opens a waiting item`() {
        assertEquals(CallbackDecision.Open(CallbackKind.WAITING), CallbackLogic.decide(null, missed(1000, waiting = true), rules))
    }

    @Test
    fun `several missed calls from one number are one item with a count`() {
        val sim = Simulation(rules)
        sim.apply(missed(1000))
        sim.apply(missed(5000))
        sim.apply(missed(9000))
        assertEquals(OpenCallback(3, 9000), sim.open)
    }

    @Test
    fun `the same call imported twice is not counted twice`() {
        val open = OpenCallback(1, 5000)
        assertEquals(CallbackDecision.None, CallbackLogic.decide(open, missed(5000), rules))
    }

    @Test
    fun `connected outgoing call closes the item`() {
        val sim = Simulation(rules)
        sim.apply(missed(1000))
        sim.apply(CallFact(ali, OUTGOING, 2000, 0)) // no answer: still open
        assertEquals(1, sim.open?.missedCount)
        sim.apply(CallFact(ali, OUTGOING, 3000, 45))
        assertEquals(null, sim.open)
        assertEquals(listOf(CloseReason.CALLED_BACK), sim.closed)
    }

    @Test
    fun `answered incoming call from the number closes the item`() {
        val sim = Simulation(rules)
        sim.apply(missed(1000))
        sim.apply(CallFact(ali, INCOMING, 8000, 30))
        assertEquals(null, sim.open)
        assertEquals(listOf(CloseReason.ANSWERED), sim.closed)
    }

    @Test
    fun `calls with another number do not close the item`() {
        val open = OpenCallback(1, 1000)
        assertEquals(CallbackDecision.None, CallbackLogic.decide(null, CallFact("+989350000000", OUTGOING, 2000, 60), rules))
        // decide is per number: the caller passes the other number's own (absent) item.
        assertTrue(CallbackLogic.decide(open, CallFact(ali, OUTGOING, 2000, 60), rules) is CallbackDecision.Close)
    }

    @Test
    fun `a call older than the last missed call does not close it`() {
        val open = OpenCallback(1, 5000)
        assertEquals(CallbackDecision.None, CallbackLogic.decide(open, CallFact(ali, OUTGOING, 4000, 60), rules))
    }

    @Test
    fun `missed after a callback opens a new item`() {
        val sim = Simulation(rules)
        sim.apply(missed(1000))
        sim.apply(CallFact(ali, OUTGOING, 2000, 60))
        sim.apply(missed(9000))
        assertEquals(OpenCallback(1, 9000), sim.open)
    }

    @Test
    fun `settings switch each kind off separately`() {
        val noMissed = rules.copy(missedEnabled = false)
        assertEquals(CallbackDecision.None, CallbackLogic.decide(null, missed(1000), noMissed))
        assertEquals(CallbackDecision.Open(CallbackKind.WAITING), CallbackLogic.decide(null, missed(1000, true), noMissed))

        val noWaiting = rules.copy(waitingEnabled = false)
        assertEquals(CallbackDecision.None, CallbackLogic.decide(null, missed(1000, true), noWaiting))
        assertEquals(CallbackDecision.Open(CallbackKind.MISSED), CallbackLogic.decide(null, missed(1000), noWaiting))
    }

    @Test
    fun `ignored numbers, hidden numbers and old history are skipped`() {
        assertEquals(CallbackDecision.None, CallbackLogic.decide(null, missed(1000), rules.copy(ignoredNumbers = setOf(ali))))
        assertEquals(CallbackDecision.None, CallbackLogic.decide(null, missed(1000, phone = ""), rules))
        assertEquals(CallbackDecision.None, CallbackLogic.decide(null, missed(1000), rules.copy(sinceMillis = 5000)))
    }

    // ---- recognizing waiting calls in the call log ----

    @Test
    fun `missed call during another call is waiting`() {
        // Main call started at 100 s and talked for 60 s.
        val active = listOf(100_000L to 60L)
        assertTrue(CallbackLogic.isWaiting(130_000, active, emptyList()))
        assertTrue("within tolerance after talk time", CallbackLogic.isWaiting(175_000, active, emptyList()))
        assertFalse("well after the call", CallbackLogic.isWaiting(200_000, active, emptyList()))
        assertFalse("before the call", CallbackLogic.isWaiting(90_000, active, emptyList()))
    }

    @Test
    fun `a recorded waiting ring marks the call as waiting`() {
        assertTrue(CallbackLogic.isWaiting(130_000, emptyList(), listOf(127_000)))
        assertFalse(CallbackLogic.isWaiting(130_000, emptyList(), listOf(100_000)))
    }

    // ---- daily summary time ----

    private val tehran = ZoneId.of("Asia/Tehran")
    private fun millis(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(tehran).toInstant().toEpochMilli()

    @Test
    fun `next summary is later today or tomorrow`() {
        assertEquals(millis(2026, 12, 10, 18, 0), DailyTime.nextRun(millis(2026, 12, 10, 9, 30), 18, 0, tehran))
        assertEquals(millis(2026, 12, 11, 18, 0), DailyTime.nextRun(millis(2026, 12, 10, 18, 0), 18, 0, tehran))
        assertEquals(millis(2026, 12, 11, 18, 0), DailyTime.nextRun(millis(2026, 12, 10, 21, 0), 18, 0, tehran))
        assertEquals(millis(2026, 12, 11, 7, 15), DailyTime.nextRun(millis(2026, 12, 10, 21, 0), 7, 15, tehran))
    }
}
