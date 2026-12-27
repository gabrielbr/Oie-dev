package app.oie.logic

import app.oie.data.AppState
import app.oie.data.Codec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** v0.61 (docs/flows/staying-connected.md): the days without a link, and trying again by itself. */
@RunWith(RobolectricTestRunner::class)
class CatchUpTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_795_020_000_000L

    @Test fun fromTheLastTimeItWasUp() {
        assertEquals(now - 5 * day, CatchUp.since(now - 5 * day, now - 9 * day, now))
        assertEquals("before v0.61: the newest message", now - 9 * day, CatchUp.since(0, now - 9 * day, now))
        assertEquals("60 days at most", now - 60 * day, CatchUp.since(now - 200 * day, 0, now))
        assertEquals("a first link brings nothing", 0L, CatchUp.since(0, 0, now))
        assertEquals("a clock set back", 0L, CatchUp.since(now + day, 0, now))
    }

    @Test fun whatTheFamilyWroteNextToTheParentStaysPrivate() {
        val h = 60L * 60 * 1000
        val s = AppState(clock = { now }).apply { kidName = "Tito"; allowed += Contact("vovo", "Vovó") }
        s.messages += Message("k", "vovo", true, now - 5 * day, Kind.TEXT, "oi vó")
        // The parent wrote an hour later, and again yesterday: only the last time is saved.
        s.parentWrote("vovo", now - day)
        val writes = listOf(now - 5 * day + h, now - day)
        val old = Message("a", "vovo", false, now - 5 * day + 2 * h, Kind.TEXT, "pode ser amanhã?")
        val before = CatchUp.parentWroteBefore(old.at, s.parentWroteAt["vovo"], writes)
        assertEquals(now - 5 * day + h, before)
        assertEquals(Inbox.Decision.DROP, s.receive(old, caughtUp = true, parentWrote = before))
        val answer = Message("b", "vovo", false, now - 5 * day + h / 2, Kind.TEXT, "oi meu amor")
        assertNull(CatchUp.parentWroteBefore(answer.at, s.parentWroteAt["vovo"], writes))
        assertTrue(s.receive(answer, caughtUp = true, parentWrote = null) != Inbox.Decision.DROP)
        assertEquals(listOf("k", "b"), s.visible("vovo").map { it.id })
    }

    @Test fun caughtUpMessagesDontAddToTheQuietSummary() {
        val s = AppState(clock = { now }).apply { kidName = "Tito"; allowed += Contact("vovo", "Vovó"); quietManual = true }
        s.receive(Message("a", "vovo", false, now - day, Kind.TEXT, "Tito, oi"), caughtUp = true)
        assertEquals(1, s.messages.size); assertEquals(0, s.quietCount)
        s.receive(Message("b", "vovo", false, now, Kind.TEXT, "Tito, oi"))
        assertEquals(1, s.quietCount)
    }

    @Test fun lastTimeUpAndWhichWhatsAppAreSaved() {
        val a = AppState().apply { lastOnlineAt = now; linkedAs = "5511900000000@s.whatsapp.net" }
        val b = AppState().also { Codec.decode(Codec.encode(a), it) }
        assertEquals(now, b.lastOnlineAt); assertEquals("5511900000000@s.whatsapp.net", b.linkedAs)
    }

    @Test fun triesAgainForeverAndEverLessOften() {
        assertEquals(listOf(1L, 2, 5, 10, 15, 30, 30), (0..6).map { LinkRetry.waitMs(it) / 60_000 })
        assertEquals(30L, LinkRetry.waitMs(500) / 60_000)
    }
}
