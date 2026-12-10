package ir.shahi.callnotes.core

import ir.shahi.callnotes.core.LineState.IDLE
import ir.shahi.callnotes.core.LineState.OFFHOOK
import ir.shahi.callnotes.core.LineState.RINGING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallEndDetectorTest {

    /** Feeds (state, time) pairs and returns every ended call. */
    private fun run(vararg events: Pair<LineState, Long>, start: DetectorState = DetectorState()): List<EndedCall> {
        var s = start
        val ended = mutableListOf<EndedCall>()
        for ((state, t) in events) {
            val (next, e) = CallEndDetector.onState(s, state, t)
            s = next
            if (e != null) ended += e
        }
        return ended
    }

    @Test
    fun `answered incoming call ends once`() {
        val ended = run(RINGING to 1000, OFFHOOK to 5000, IDLE to 65000)
        assertEquals(listOf(EndedCall(1000, 65000, CallDirection.INCOMING)), ended)
    }

    @Test
    fun `outgoing call`() {
        val ended = run(OFFHOOK to 1000, IDLE to 30000)
        assertEquals(listOf(EndedCall(1000, 30000, CallDirection.OUTGOING)), ended)
    }

    @Test
    fun `missed or rejected call`() {
        val ended = run(RINGING to 1000, IDLE to 9000)
        assertEquals(listOf(EndedCall(1000, 9000, CallDirection.MISSED)), ended)
    }

    @Test
    fun `duplicate broadcasts produce a single event`() {
        // With READ_CALL_LOG Android delivers every state twice (with and without the number).
        val ended = run(
            RINGING to 1000, RINGING to 1001,
            OFFHOOK to 5000, OFFHOOK to 5001,
            IDLE to 60000, IDLE to 60001,
        )
        assertEquals(1, ended.size)
        assertEquals(1000L, ended[0].startedAt)
    }

    @Test
    fun `idle without a preceding call is ignored`() {
        assertTrue(run(IDLE to 1000, IDLE to 2000).isEmpty())
    }

    @Test
    fun `call waiting during an active call keeps the first call and ends once`() {
        val ended = run(OFFHOOK to 1000, RINGING to 20000, OFFHOOK to 25000, IDLE to 90000)
        assertEquals(listOf(EndedCall(1000, 90000, CallDirection.OUTGOING, waitingRingTimes = listOf(20000))), ended)
    }

    /** Feeds (state, time) pairs and returns every line event. */
    private fun events(vararg input: Pair<LineState, Long>): List<LineEvent> {
        var s = DetectorState()
        val out = mutableListOf<LineEvent>()
        for ((state, t) in input) {
            val (next, _, ev) = CallEndDetector.onState(s, state, t)
            s = next
            out += ev
        }
        return out
    }

    @Test
    fun `waiting call that stops ringing during the call`() {
        val ev = events(RINGING to 1000, OFFHOOK to 2000, RINGING to 30000, RINGING to 30001, OFFHOOK to 45000, IDLE to 90000)
        assertEquals(listOf(LineEvent.WaitingStarted(30000), LineEvent.WaitingStopped(45000)), ev)
    }

    @Test
    fun `waiting call still ringing when the session ends`() {
        val ev = events(OFFHOOK to 1000, RINGING to 30000, IDLE to 50000)
        assertEquals(listOf(LineEvent.WaitingStarted(30000), LineEvent.WaitingStopped(50000)), ev)
        val ended = run(OFFHOOK to 1000, RINGING to 30000, IDLE to 50000)
        assertEquals(listOf(30000L), ended.single().waitingRingTimes)
        assertEquals(CallDirection.OUTGOING, ended.single().guess)
    }

    @Test
    fun `two waiting calls in one session are both recorded`() {
        val ended = run(
            OFFHOOK to 1000,
            RINGING to 10000, OFFHOOK to 20000,
            RINGING to 40000, OFFHOOK to 50000,
            IDLE to 60000,
        )
        assertEquals(listOf(10000L, 40000L), ended.single().waitingRingTimes)
    }

    @Test
    fun `ordinary incoming answer is not a waiting call`() {
        assertTrue(events(RINGING to 1000, OFFHOOK to 2000, IDLE to 9000).isEmpty())
    }

    @Test
    fun `next session starts without old waiting rings`() {
        val ended = run(
            OFFHOOK to 1000, RINGING to 5000, OFFHOOK to 8000, IDLE to 20000,
            RINGING to 30000, IDLE to 35000,
        )
        assertEquals(2, ended.size)
        assertTrue(ended[1].waitingRingTimes.isEmpty())
        assertEquals(CallDirection.MISSED, ended[1].guess)
    }

    @Test
    fun `two consecutive calls give two events`() {
        val ended = run(
            RINGING to 1000, OFFHOOK to 2000, IDLE to 30000,
            OFFHOOK to 40000, IDLE to 50000,
        )
        assertEquals(2, ended.size)
        assertEquals(CallDirection.INCOMING, ended[0].guess)
        assertEquals(CallDirection.OUTGOING, ended[1].guess)
        assertEquals(40000L, ended[1].startedAt)
    }

    @Test
    fun `stale state after a lost IDLE broadcast does not produce a bogus long call`() {
        val stale = DetectorState(OFFHOOK, callStartedAt = 0, wentOffhook = true)
        val later = CallEndDetector.STALE_AFTER_MILLIS + 10_000
        val ended = run(RINGING to later, OFFHOOK to later + 1000, IDLE to later + 20000, start = stale)
        assertEquals(listOf(EndedCall(later, later + 20000, CallDirection.INCOMING)), ended)
    }

    @Test
    fun `state resets to idle after the call`() {
        val (s, _) = CallEndDetector.onState(DetectorState(OFFHOOK, 1000, true), IDLE, 5000)
        assertEquals(DetectorState(), s)
    }

    @Test
    fun `line state parsing`() {
        assertEquals(IDLE, LineState.fromExtra("IDLE"))
        assertEquals(RINGING, LineState.fromExtra("RINGING"))
        assertEquals(OFFHOOK, LineState.fromExtra("OFFHOOK"))
        assertNull(LineState.fromExtra(null))
    }

    // ---- matching the call log row ----

    private val ended = EndedCall(startedAt = 100_000, endedAt = 160_000, guess = CallDirection.INCOMING)

    @Test
    fun `picks the newest row inside the call window`() {
        val rows = listOf(
            CallLogRow(1, "0912", 1, date = 10_000, durationSeconds = 30),     // older call
            CallLogRow(2, "0935", 1, date = 101_500, durationSeconds = 55),    // this call
        )
        assertEquals(2L, CallLogMatching.pick(rows, ended)?.id)
    }

    @Test
    fun `session rows include the waiting call written before the main call`() {
        val session = EndedCall(startedAt = 100_000, endedAt = 200_000, guess = CallDirection.OUTGOING, waitingRingTimes = listOf(130_000))
        val waitingOnly = listOf(CallLogRow(10, "0935", 3, date = 130_000, durationSeconds = 0))
        assertEquals(1, CallLogMatching.sessionRows(waitingOnly, session).size)
        assertFalse("main call row not written yet", CallLogMatching.hasMainRow(waitingOnly, session))
        val both = waitingOnly + CallLogRow(11, "0912", 2, date = 100_400, durationSeconds = 95)
        assertTrue(CallLogMatching.hasMainRow(both, session))
        assertEquals(listOf(11L, 10L), CallLogMatching.sessionRows(both, session).map { it.id })
    }

    @Test
    fun `returns null when the row is not written yet`() {
        val rows = listOf(CallLogRow(1, "0912", 1, date = 10_000, durationSeconds = 30))
        assertNull(CallLogMatching.pick(rows, ended))
    }

    @Test
    fun `tolerates small clock differences`() {
        val rows = listOf(CallLogRow(3, "0912", 2, date = 100_000 - 9_000, durationSeconds = 40))
        assertNotNull(CallLogMatching.pick(rows, ended))
    }

    @Test
    fun `ignores voicemail and blocked rows`() {
        val rows = listOf(
            CallLogRow(4, "0912", 4, date = 101_000, durationSeconds = 0),
            CallLogRow(5, "0912", 6, date = 102_000, durationSeconds = 0),
        )
        assertNull(CallLogMatching.pick(rows, ended))
    }

    @Test
    fun `call log types map to directions`() {
        assertEquals(CallDirection.INCOMING, CallDirection.fromCallLogType(1))
        assertEquals(CallDirection.OUTGOING, CallDirection.fromCallLogType(2))
        assertEquals(CallDirection.MISSED, CallDirection.fromCallLogType(3))
        assertEquals(CallDirection.MISSED, CallDirection.fromCallLogType(5))
        assertEquals(CallDirection.INCOMING, CallDirection.fromCallLogType(7))
        assertNull(CallDirection.fromCallLogType(4))
        assertNull(CallDirection.fromCallLogType(6))
    }

    // ---- notification policy ----

    private val rules = NotifyRules()

    @Test
    fun `default rules notify answered incoming and outgoing calls of 10 s or more`() {
        assertTrue(NotificationPolicy.shouldNotify(CallDirection.INCOMING, 10, "+989121234567", false, rules))
        assertTrue(NotificationPolicy.shouldNotify(CallDirection.OUTGOING, 120, "+989121234567", true, rules))
        assertFalse(NotificationPolicy.shouldNotify(CallDirection.INCOMING, 9, "+989121234567", false, rules))
        assertFalse(NotificationPolicy.shouldNotify(CallDirection.MISSED, 0, "+989121234567", false, rules))
    }

    @Test
    fun `missed calls ignore the minimum duration when enabled`() {
        val r = rules.copy(missed = true)
        assertTrue(NotificationPolicy.shouldNotify(CallDirection.MISSED, 0, "+989121234567", false, r))
    }

    @Test
    fun `ignored numbers and unknown-only rule`() {
        val r = rules.copy(ignoredNumbers = setOf("+989121234567"), unknownOnly = true)
        assertFalse(NotificationPolicy.shouldNotify(CallDirection.INCOMING, 60, "+989121234567", false, r))
        assertFalse(NotificationPolicy.shouldNotify(CallDirection.INCOMING, 60, "+989350000000", true, r))
        assertTrue(NotificationPolicy.shouldNotify(CallDirection.INCOMING, 60, "+989350000000", false, r))
    }

    @Test
    fun `direction switches`() {
        val r = rules.copy(incoming = false, minDurationSeconds = 0)
        assertFalse(NotificationPolicy.shouldNotify(CallDirection.INCOMING, 60, "1", false, r))
        assertTrue(NotificationPolicy.shouldNotify(CallDirection.OUTGOING, 0, "1", false, r))
    }
}
