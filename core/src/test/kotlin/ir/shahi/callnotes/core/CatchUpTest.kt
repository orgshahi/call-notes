package ir.shahi.callnotes.core

import ir.shahi.callnotes.core.CallDirection.INCOMING
import ir.shahi.callnotes.core.CallDirection.MISSED
import ir.shahi.callnotes.core.CallDirection.OUTGOING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatchUpTest {

    private val minute = 60_000L
    private val now = 1_800_000_000_000L

    private fun call(
        id: Long,
        direction: CallDirection = INCOMING,
        minutesAgo: Long = 1,
        seconds: Long = 30,
        item: Long? = null,
        wanted: Boolean = true,
    ) = PendingCall(id, direction, now - minutesAgo * minute - seconds * 1000, seconds, item, wanted)

    private fun actions(vararg calls: PendingCall) =
        CatchUpPlanner.plan(calls.toList(), now).associate { it.callId to it.action }

    /** The database side: a set of calls still pending, claimed at most once. */
    private class Ledger {
        val pending = mutableSetOf<Long>()
        val shown = mutableListOf<Pair<Long, NotifyAction>>()

        fun add(vararg calls: PendingCall) = calls.forEach { pending += it.callId }

        fun run(calls: List<PendingCall>, now: Long) {
            val stillPending = calls.filter { it.callId in pending }
            CatchUpPlanner.execute(
                CatchUpPlanner.plan(stillPending, now),
                claim = { pending.remove(it) },
                show = { shown += it.callId to it.action },
            )
        }
    }

    @Test
    fun `answered call that the settings want gets a note notification`() {
        assertEquals(NotifyAction.AFTER_CALL, actions(call(1))[1L])
    }

    @Test
    fun `answered call the settings do not want gets nothing`() {
        assertEquals(NotifyAction.NONE, actions(call(1, wanted = false))[1L])
    }

    @Test
    fun `missed call on the list gets a call-back notification, other missed calls nothing`() {
        val a = actions(call(1, MISSED, seconds = 0, item = 7), call(2, MISSED, seconds = 0, item = null))
        assertEquals(NotifyAction.CALLBACK, a[1L])
        assertEquals(NotifyAction.NONE, a[2L])
    }

    @Test
    fun `several missed calls of one item found together announce it once, on the latest`() {
        val a = actions(
            call(3, MISSED, minutesAgo = 5, seconds = 0, item = 7),
            call(1, MISSED, minutesAgo = 20, seconds = 0, item = 7),
            call(2, MISSED, minutesAgo = 10, seconds = 0, item = 7),
        )
        assertEquals(NotifyAction.NONE, a[1L])
        assertEquals(NotifyAction.NONE, a[2L])
        assertEquals(NotifyAction.CALLBACK, a[3L])
    }

    @Test
    fun `calls found more than three hours after they ended are only recorded`() {
        val a = actions(
            call(1, minutesAgo = 181),
            call(2, MISSED, minutesAgo = 200, seconds = 0, item = 7),
            call(3, OUTGOING, minutesAgo = 179),
        )
        assertEquals(NotifyAction.TOO_OLD, a[1L])
        assertEquals(NotifyAction.TOO_OLD, a[2L])
        assertEquals(NotifyAction.AFTER_CALL, a[3L])
    }

    @Test
    fun `a long call is judged by when it ended, not when it started`() {
        // Started 4 hours ago, talked for 2 hours: ended 2 hours ago.
        val a = actions(call(1, minutesAgo = 120, seconds = 2 * 60 * 60))
        assertEquals(NotifyAction.AFTER_CALL, a[1L])
    }

    @Test
    fun `every pending call gets exactly one entry, oldest first`() {
        val plan = CatchUpPlanner.plan(
            listOf(call(2, minutesAgo = 1), call(1, minutesAgo = 300), call(3, MISSED, minutesAgo = 2, seconds = 0)),
            now,
        )
        assertEquals(listOf(1L, 3L, 2L), plan.map { it.callId })
    }

    @Test
    fun `a call is notified once even when several paths see it`() {
        val ledger = Ledger()
        val calls = listOf(call(1), call(2, MISSED, seconds = 0, item = 7))
        ledger.add(*calls.toTypedArray())

        ledger.run(calls, now) // end-of-call receiver
        ledger.run(calls, now) // 15-minute worker
        ledger.run(calls, now) // app opened

        assertEquals(listOf(1L to NotifyAction.AFTER_CALL, 2L to NotifyAction.CALLBACK), ledger.shown)
        assertTrue(ledger.pending.isEmpty())
    }

    @Test
    fun `a call the receiver missed is found by the next run`() {
        val ledger = Ledger()
        val first = call(1, minutesAgo = 30)
        ledger.add(first)
        ledger.run(listOf(first), now) // receiver handled the first call

        // The receiver was killed for the second call: only the row exists.
        val second = call(2, OUTGOING, minutesAgo = 10)
        ledger.add(second)
        ledger.run(listOf(first, second), now) // worker

        assertEquals(listOf(1L to NotifyAction.AFTER_CALL, 2L to NotifyAction.AFTER_CALL), ledger.shown)
    }

    @Test
    fun `nothing is shown when the claim is lost to another path`() {
        val plan = CatchUpPlanner.plan(listOf(call(1)), now)
        val shown = CatchUpPlanner.execute(plan, claim = { false }, show = { error("must not show") })
        assertTrue(shown.isEmpty())
    }

    @Test
    fun `catch-up waits while a call is in progress, except at the end of a call`() {
        assertTrue(CatchUpPlanner.shouldDefer(CatchUpSource.PERIODIC, LineState.OFFHOOK))
        assertTrue(CatchUpPlanner.shouldDefer(CatchUpSource.APP_OPEN, LineState.RINGING))
        assertFalse(CatchUpPlanner.shouldDefer(CatchUpSource.BOOT, LineState.IDLE))
        assertFalse(CatchUpPlanner.shouldDefer(CatchUpSource.AFTER_CALL, LineState.OFFHOOK))
    }
}
