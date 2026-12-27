package app.oie.logic

import app.oie.data.AppState
import app.oie.data.Codec
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * v0.59, issue #90: the same WhatsApp message reached the tablet twice (WhatsApp sends again after a
 * reconnect), was kept twice, and the chat crashed on open: "Key … was already used" in the chat's list.
 */
@RunWith(RobolectricTestRunner::class)
class DuplicateMessageTest {
    private fun ready() = AppState().apply {
        parentName = "Ana"; kidName = "Tito"
        link.pretendLinked()
        allowed.addAll(link.contacts().take(5))
    }
    private val vovo = "vovo"

    @Test fun aMessageThatArrivesTwiceIsKeptOnce() {
        val s = ready()
        val m = Message("AC8B09F24F28E339D43C8B00802E6228", vovo, false, System.currentTimeMillis(), Kind.TEXT, "Tito, tem bolo")
        val first = s.receive(m)
        val again = s.receive(m)
        assertEquals(Inbox.Decision.NOTIFY, first)
        assertEquals(Inbox.Decision.DROP, again)
        assertEquals(1, s.messages.count { it.id == m.id })
    }

    @Test fun duplicatesAlreadySavedOnTheTabletAreCleanedWhenOieLoads() {
        val a = ready()
        val m = Message("X1", vovo, false, 1000, Kind.TEXT, "Tito, oi")
        a.messages += m; a.messages += m.copy(); a.messages += Message("X2", vovo, true, 2000, Kind.TEXT, "oi vó")
        val b = AppState().also { Codec.decode(Codec.encode(a), it) }
        assertEquals(listOf("X1", "X2"), b.messages.map { it.id })
    }

    @Test fun theSameIdInTwoChatsIsTwoMessages() {
        val a = ready()
        a.messages += Message("X1", vovo, false, 1000, Kind.TEXT, "Tito, oi")
        a.messages += Message("X1", "primos", false, 1000, Kind.TEXT, "Tito, oi")
        val b = AppState().also { Codec.decode(Codec.encode(a), it) }
        assertEquals(2, b.messages.size)
    }

    @Test fun theChatNeverListsAnIdTwice() {
        val s = ready()
        val m = Message("X1", vovo, false, System.currentTimeMillis(), Kind.TEXT, "Tito, oi")
        s.messages += m; s.messages += m.copy(text = "Tito, oi (again)")
        assertEquals(1, s.visible(vovo).count { it.id == "X1" })
    }

    // v0.60: "Apagar para todos" turns the message into "Mensagem apagada".
    @Test fun aDeletedMessageSaysSo() {
        val s = ready()
        s.receive(Message("A1", vovo, false, System.currentTimeMillis(), Kind.TEXT, "Tito, oi"))
        assertEquals(Inbox.Decision.DELETE, s.receive(Message("R1", vovo, false, System.currentTimeMillis(), Kind.DELETED, replyTo = "A1")))
        assertEquals(Kind.DELETED, s.messages.single { it.id == "A1" }.kind)
        assertEquals(Kind.DELETED, s.visible(vovo).single { it.id == "A1" }.kind)
    }

    // v0.60: a deletion can arrive before its message; the message is then dropped.
    @Test fun aDeletionBeforeItsMessageDropsTheMessage() {
        val s = ready()
        assertEquals(Inbox.Decision.DROP, s.receive(Message("R1", vovo, false, System.currentTimeMillis(), Kind.DELETED, replyTo = "A1")))
        assertEquals(Inbox.Decision.DROP, s.receive(Message("A1", vovo, false, System.currentTimeMillis(), Kind.TEXT, "Tito, oi")))
        assertEquals(0, s.messages.count { it.id == "A1" })
    }

    // v0.60: a message the kid never saw leaves no trace when it's deleted.
    @Test fun aDeletedMessageTheKidNeverSawLeavesNoTrace() {
        val s = ready()
        s.messages += Message("P1", vovo, false, System.currentTimeMillis(), Kind.TEXT, "Filha, me liga") // stored, but private
        assertEquals(0, s.visible(vovo).count { it.id == "P1" })
        assertEquals(Inbox.Decision.DELETE, s.receive(Message("R2", vovo, false, System.currentTimeMillis(), Kind.DELETED, replyTo = "P1")))
        assertEquals(0, s.messages.count { it.id == "P1" })
    }

    // v0.62: a sticker's sound is saved with it, and goes when the sticker is deleted for everyone.
    @Test fun aStickersSoundIsSavedAndGoesWithIt() {
        val a = ready()
        a.messages += Message("k1", vovo, true, 1000, Kind.TEXT, "oi vó")
        a.messages += Message("s1", vovo, false, 2000, Kind.STICKER, replyTo = "k1", media = "s.sealed", sound = "a.sealed")
        val b = AppState().also { Codec.decode(Codec.encode(a), it) }
        assertEquals("a.sealed", b.messages.last().sound); assertEquals(null, b.messages.first().sound)
        assertEquals(Inbox.Decision.DELETE, b.receive(Message("r", vovo, false, 3000, Kind.DELETED, replyTo = "s1")))
        assertEquals(null, b.messages.last().sound)
    }
}
