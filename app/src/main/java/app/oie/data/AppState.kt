package app.oie.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.oie.logic.Contact
import app.oie.logic.Kind
import app.oie.logic.Message
import app.oie.logic.MessageRule
import app.oie.logic.Pin
import app.oie.logic.QuietHours
import app.oie.logic.QuietPeriod
import java.security.MessageDigest
import java.time.LocalDateTime

/** Where the app is (the files in docs/flows). System Back walks this backwards. */
/** v0.38: how a chat opens from a card on the home (flow kid-home-and-attach.md). */
enum class Start { NONE, WRITE, RECORD }

sealed interface Route {
    data class Setup(val step: Int) : Route // 0 welcome, 1 risk, 2 link, 3 names, 4 pin, 5 contacts, 6 quiet, 7 done
    data object KidHome : Route
    /** v0.38: [start] is what the home's card asked for: the keyboard up (Escrever) or a recording running (Gravar áudio). */
    data class Conversation(val contactId: String, val start: Start = Start.NONE) : Route
    data object ParentPin : Route
    data class Parent(val section: Int) : Route // 0 contacts, 1 quiet hours, 2 connection, 3 about
    data object Pair : Route // Conexão › Conectar o WhatsApp
    /** Esqueci o PIN (v0.34): 0 = link WhatsApp again (the proof), 1 = the new PIN. */
    data class ForgotPin(val stage: Int) : Route
}

/**
 * The whole app state, in memory for v0.1. Next: persist on the tablet (encrypted), never on a server.
 */
/** [clock] is the real time in the app; tests pin it so screenshots stay the same on every run. */
class AppState(val link: SampleLink = SampleLink(), val clock: () -> Long = System::currentTimeMillis) {
    var route: Route by mutableStateOf(Route.Setup(0))
    var parentName by mutableStateOf("")
    var kidName by mutableStateOf("")
    /** The kid's nicknames (v0.21): any of them, or [kidName], starts a message for the kid and works in commands. */
    val kidNicknames = mutableStateListOf<String>()
    /** The emoji before the kid's bold name on WhatsApp (v0.22): "😎*Tito*: Oi, vó". Empty = none. */
    var kidEmoji by mutableStateOf("")
    /** The parent turned on "Bolha na tela" (v0.25). */
    var bubbleOn by mutableStateOf(false)
    /** The gentle nudge (v0.33): off until the parent turns it on in Ajustes. */
    var nudgeOn by mutableStateOf(false)
    /** "Agora não" on a nudge: the contact id and when (v0.33). That person isn't nudged again for a week. */
    val nudgeDismissed = mutableStateMapOf<String, Long>()
    /**
     * Esqueci o PIN (v0.34): the WhatsApp the tablet was linked to before the parent asked for a new
     * PIN, kept until the same WhatsApp links again (the proof it's the parent). "" when no reset is running.
     */
    var pinResetFrom by mutableStateOf("")
    /** The kid has reacted once (v0.34): the "hold a message" hint goes. */
    var reactTipUsed by mutableStateOf(false)
    /** Family statuses (v0.36): off until the parent turns them on. */
    var statusesOn by mutableStateOf(false)
    /** When the kid's side was linked to the real WhatsApp: nothing from before it is shown (rule L6). */
    var linkedSince by mutableStateOf(0L)
    /** The family's live statuses. */
    val statuses = mutableStateListOf<app.oie.logic.Status>()

    /** A status from the link (v0.36). Kept only by the rules in Statuses.keep; returns whether it was. */
    fun receiveStatus(s: app.oie.logic.Status, now: Long = clock()): Boolean {
        val from = allowed.firstOrNull { it.id == s.contactId }
        if (!app.oie.logic.Statuses.keep(statusesOn, from, s.at, linkedSince, now) || statuses.any { it.id == s.id }) return false
        statuses += s
        return true
    }

    /** Its owner deleted it. Returns its media file, for the caller to delete. */
    fun removeStatus(id: String): String? {
        val i = statuses.indexOfFirst { it.id == id }
        return if (i < 0) null else statuses.removeAt(i).media
    }

    /** A day has passed (or statuses were turned off): they go. Returns their media files to delete. */
    fun expireStatuses(now: Long = clock()): List<String> {
        // v0.37: the kid's own stay until they end (they're live on WhatsApp), even if posting is turned off.
        val gone = statuses.filter {
            !app.oie.logic.Statuses.alive(it, now) || (!it.mine && (!statusesOn || allowed.none { c -> c.id == it.contactId && !c.paused }))
        }
        statuses.removeAll(gone.toSet())
        return gone.mapNotNull { it.media }
    }

    /** The kid saw it: marked here and on WhatsApp (the owner's choice: the poster sees the parent's account). */
    fun viewStatus(id: String) {
        val i = statuses.indexOfFirst { it.id == id }
        if (i < 0 || statuses[i].viewed) return
        statuses[i] = statuses[i].copy(viewed = true)
        wa.markStatusViewed(statuses[i])
    }

    /** The kid's reaction; the same one again takes it away. */
    fun reactToStatus(id: String, emoji: String) {
        val i = statuses.indexOfFirst { it.id == id }
        if (i < 0) return
        val send = if (statuses[i].reaction == emoji) "" else emoji
        statuses[i] = statuses[i].copy(reaction = send)
        wa.reactToStatus(statuses[i], send)
    }

    /**
     * The kid's answer to a status: a message in the poster's chat, quoting the status, shown in the kid's
     * chat with them too. Returns the message, or null when the status is gone.
     */
    fun replyToStatus(id: String, text: String, quote: String, now: Long = clock()): Message? {
        val s = statuses.firstOrNull { it.id == id } ?: return null
        if (text.isBlank()) return null
        val m = Message("k${System.nanoTime()}", s.contactId, true, now, Kind.TEXT, text.trim(), replyTo = s.id, sender = s.poster, statusQuote = quote)
        messages += m
        wa.send(m)
        return m
    }

    /** v0.37: the kid may post statuses (off until the parent turns it on; needs [statusesOn]). */
    var postingOn by mutableStateOf(false)

    /** v0.41: mark the parent's own line unread after each kid message. Off unless the parent turns it on (low-risk pass). */
    var markUnreadOn by mutableStateOf(false)
    /** v0.47: the first message in each chat introduces Oiê (on by default, the owner's choice); and the chats already introduced. */
    var introOn by mutableStateOf(true)
    /** v0.55: what reaches the kid is marked read on the parent's WhatsApp as it arrives (on by default, the owner's choice). */
    var markReadOn by mutableStateOf(true)
    /** v0.48: how the kid's home shows people ("list", "photos", "mosaic"); empty = the device's default. */
    var homeView by mutableStateOf("")
    val introduced = mutableStateListOf<String>()
    /** v0.54: the WhatsApp (its own chat id) that sent those intros; a new link starts them over (Intro.accountChanged). */
    var introducedBy by mutableStateOf("")

    /** v0.61: the last time the link was known to be up, and which WhatsApp it was (its own chat id): what a new link catches up from. */
    var lastOnlineAt by mutableStateOf(0L)
    var linkedAs by mutableStateOf("")
    /** v0.61: Android may turn Oiê off when the tablet is idle (Battery.limits). Read from Android, never saved. */
    var batteryLimits by mutableStateOf(false)

    /** v0.54: every new WhatsApp link introduces Oiê again in every chat (docs/flows/intro-message.md). */
    fun forgetIntros() { introduced.clear(); introducedBy = "" }

    /** Who sees the kid's statuses: the people in Contatos the kid can reach (Statuses.audience). */
    fun statusAudience(): List<app.oie.logic.Contact> = app.oie.logic.Statuses.audience(allowed)

    /** The kid's live statuses, oldest first. */
    fun myStatuses(now: Long = clock()): List<app.oie.logic.Status> = app.oie.logic.Statuses.of(statuses, app.oie.logic.Statuses.MINE, now)

    /**
     * The kid posts a status (v0.37): kept as the kid's own, with the people it goes to, and handed to the
     * link. Null when posting is off or nobody can see it (never the parent's whole audience).
     */
    fun postStatus(kind: Kind, text: String = "", media: String? = null, durationSec: Int = 0, now: Long = clock()): app.oie.logic.Status? {
        val people = statusAudience()
        if (!statusesOn || !postingOn || people.isEmpty()) return null
        if (kind == Kind.TEXT && (text.isBlank() || text.length > app.oie.logic.Statuses.TEXT_MAX)) return null
        val s = app.oie.logic.Status("k${System.nanoTime()}", app.oie.logic.Statuses.MINE, "", now, kind, text.trim(), media,
            durationSec = durationSec, viewed = true, audience = people.map { it.id }, posting = true)
        statuses += s
        wa.postStatus(s)
        return s
    }

    /** What the link says about a post: taken by WhatsApp, or not. */
    fun statusPosted(id: String, ok: Boolean) {
        val i = statuses.indexOfFirst { it.id == id }
        if (i >= 0) statuses[i] = statuses[i].copy(posting = false, failed = !ok)
    }

    /** "Tentar de novo" on a post that failed: the same status, the same people. */
    fun retryStatus(id: String) {
        val i = statuses.indexOfFirst { it.id == id && it.mine && it.failed }
        if (i < 0) return
        statuses[i] = statuses[i].copy(posting = true, failed = false)
        wa.postStatus(statuses[i])
    }

    /** "Apagar para todos": taken back from the people it went to. Returns its media file, for the caller to delete. */
    fun deleteMyStatus(id: String): String? {
        val i = statuses.indexOfFirst { it.id == id && it.mine }
        if (i < 0) return null
        val s = statuses.removeAt(i)
        if (!s.failed) wa.deleteStatus(s)
        return s.media
    }

    /** The reaction the kid used last (v0.34): shown first in the sheet. */
    var lastReaction by mutableStateOf<String?>(null)
    /** When the kid last sent "Preciso de você" (v0.33), for the 5-minute gap. */
    var needYouAt by mutableStateOf(0L)
    /** The kid's name first, then the nicknames. */
    fun kidNames(): List<String> = app.oie.logic.KidNames.all(kidName, kidNicknames)
    /** When this run of the app started: right after an update the link is still on its way (v0.24). */
    val startedAt: Long = clock()

    /** The link as the screens show it: connected, connecting (for 30 s), or down (LinkView, v0.24). */
    fun linkShown(now: Long = clock()): app.oie.logic.LinkView.Shown {
        if (!realMode) return if (wa.connected) app.oie.logic.LinkView.Shown.CONNECTED else app.oie.logic.LinkView.Shown.DOWN
        val s = linkState.status
        val trying = s == LinkState.Status.Off || s == LinkState.Status.Connecting || s == LinkState.Status.Disconnected
        return app.oie.logic.LinkView.of(wa.connected, linkState.on, trying, maxOf(linkState.downSince, startedAt), now)
    }
    /** The contacts on the kid's side: the allowed ones the parent hasn't paused from their WhatsApp (v0.21). */
    val reachable: List<Contact> get() = allowed.filter { !it.paused }

    /** v0.42: the kid's own order and favorites on the home (HomeOrder). Contact ids; the parent's order is untouched. */
    val kidOrder = androidx.compose.runtime.mutableStateListOf<String>()
    val favorites = androidx.compose.runtime.mutableStateListOf<String>()
    /** The people on the kid's home, in the kid's order: favorites first. */
    val homePeople: List<Contact> get() = app.oie.logic.HomeOrder.order(reachable, favorites.toSet(), kidOrder)
    /** v0.50: the home's three sections (Novas, Pessoas, Grupos); see HomeOrder.sections. */
    val homeSections: app.oie.logic.HomeOrder.Sections get() = app.oie.logic.HomeOrder.sections(homePeople, reachable.mapNotNull { ct -> latestNew(ct.id)?.let { ct.id to it } }.toMap())
    /** When the newest unread message from this person arrived, or null when everything is read. */
    fun latestNew(contactId: String): Long? = visible(contactId).filter { !it.fromKid && it.at > lastSeen.getOrDefault(contactId, 0L) }.maxOfOrNull { it.at }
    fun moveOnHome(id: String, delta: Int) {
        val next = app.oie.logic.HomeOrder.move(reachable, favorites.toSet(), kidOrder, id, delta)
        kidOrder.clear(); kidOrder.addAll(next)
    }
    fun toggleFavorite(id: String) {
        val (favs, next) = app.oie.logic.HomeOrder.toggleFavorite(reachable, favorites.toSet(), kidOrder, id)
        favorites.clear(); favorites.addAll(favs); kidOrder.clear(); kidOrder.addAll(next)
    }
    /** SHA-256 of the PIN, never the PIN itself. */
    internal var pinHash: String? = null
    val pinGuard = Pin.Guard()
    var kidNoticeSeen by mutableStateOf(false)
    /** The kid asked the parent to add someone (owner, 2026-11-18). No names, no typing: just a flag. */
    var addRequested by mutableStateOf(false)
    /** The parent opened a contact once (v0.19): the "tap someone" hint in Contatos goes (less-is-more: no permanent hints). */
    var contactTipUsed by mutableStateOf(false)
    val allowed = mutableStateListOf<Contact>()
    val periods = mutableStateListOf<QuietPeriod>().apply { addAll(QuietHours.presets) }
    val messages = mutableStateListOf<Message>()
    /** The rule test with the parent's real WhatsApp (docs/flows/rule-test.md). */
    val linkState = LinkState()
    /** The kid's side uses the parent's real WhatsApp (v0.8). Off until the parent turns it on; there's no way back but unlinking. */
    var realMode by mutableStateOf(false)
    /** The real link, set by the app (OieApp); null in tests. */
    var real: WhatsAppLink? = null
    /** The link the kid's side talks through: the real one once the parent turned it on, else the sample. */
    val wa: WhatsAppLink get() = if (realMode) real ?: link else link
    /** Stickers from the parent's own chat: new ones the kid can save, and saved ones (v0.10). */
    val stickers = mutableStateListOf<app.oie.logic.FamilySticker>()

    /** A new sticker from the parent. Returns the file names that dropped off (for the caller to delete). */
    fun offerSticker(s: app.oie.logic.FamilySticker): List<String> {
        if (stickers.any { it.id == s.id }) return listOf(s.media)
        stickers.add(0, s)
        val dropped = mutableListOf<String>()
        while (stickers.count { !it.saved } > NEW_STICKERS_MAX) {
            val old = stickers.last { !it.saved }; stickers.remove(old); dropped += old.media
        }
        return dropped
    }

    fun saveSticker(id: String) {
        val i = stickers.indexOfFirst { it.id == id }
        if (i >= 0) { val s = stickers.removeAt(i).copy(saved = true); stickers.add(stickers.count { !it.saved }, s) }
    }

    /** The kid taps a reaction on [id] (v0.33): it shows at once and goes to WhatsApp; the same one again takes it away. */
    fun react(id: String, emoji: String) {
        val i = messages.indexOfFirst { it.id == id }
        if (i < 0) return
        reactTipUsed = true
        lastReaction = emoji
        val (send, after) = app.oie.logic.Reactions.kidTaps(messages[i].reactions, emoji)
        messages[i] = messages[i].copy(reactions = after)
        wa.react(messages[i], send)
    }

    /** A family member's reaction from WhatsApp (v0.33). Only on a message the kid already has. */
    fun reacted(targetId: String, chatId: String, who: String, emoji: String) {
        val i = messages.indexOfFirst { it.id == targetId && it.chatId == chatId }
        if (i >= 0) messages[i] = messages[i].copy(reactions = app.oie.logic.Reactions.set(messages[i].reactions, who, emoji))
    }

    /** Receipts from WhatsApp (v0.33): the kid's messages move to delivered or read, never back. */
    fun heard(ids: Collection<String>, r: app.oie.logic.Receipt) {
        for (i in messages.indices) {
            val m = messages[i]
            if (m.fromKid && m.id in ids) app.oie.logic.Receipts.raise(m.receipt, r).let { if (it != m.receipt) messages[i] = m.copy(receipt = it) }
        }
    }

    /**
     * "Preciso de você" (v0.33): "Preciso de você." to every marked person, as the kid's own message, so
     * it shows in each chat. Returns false while the 5-minute gap runs, or with nobody marked. It goes
     * in quiet hours too: the parent chose these people for this.
     */
    fun sendNeedYou(text: String, now: Long = clock()): Boolean {
        val to = app.oie.logic.NeedYou.to(allowed)
        if (to.isEmpty() || app.oie.logic.NeedYou.waitMs(needYouAt, now) > 0) return false
        needYouAt = now
        to.forEachIndexed { n, c ->
            val m = Message("n${System.nanoTime()}$n", c.id, true, now, Kind.TEXT, text)
            messages += m
            wa.send(m)
        }
        return true
    }

    /** Messages the kid sent that didn't go out (rule L4: one retry, then the kid is told). */
    val failed = mutableStateListOf<String>()

    /** Turns the kid's side to the real WhatsApp: the sample chats and contacts go; the parent picks real ones. */
    fun goReal() {
        realMode = true
        linkedSince = clock()
        allowed.clear(); messages.clear(); drafts.clear(); lastSeen.clear(); parentWroteAt.clear(); failed.clear(); quietCount = 0
    }
    /** Unsent drafts per contact (flow: Remembers). */
    val drafts = mutableStateMapOf<String, String>()
    /** The last photo source the kid used, opened first next time (flow: Remembers). */
    var lastPhotoSource by mutableStateOf("camera")

    fun setPin(pin: String) { pinHash = hash(pin) }
    fun checkPin(pin: String, now: Long): Boolean = pinGuard.attempt(pinHash == hash(pin), now)

    /** v0.43: quiet hours turned on now from the parent's WhatsApp ("/Tito silêncio"), until "/Tito liberar". */
    var quietManual by mutableStateOf(false)
    /** The periods in force, with the parent's "silêncio agora" first. */
    val quietPeriods: List<QuietPeriod> get() = if (quietManual) listOf(QuietHours.manual) + periods else periods
    fun quietNow(now: LocalDateTime = LocalDateTime.now()): QuietPeriod? = QuietHours.active(quietPeriods, now)
    fun canSend(contact: Contact, now: LocalDateTime = LocalDateTime.now()) = QuietHours.canSend(quietPeriods, contact, now)

    /** Messages the kid sees in a chat: the approved rule (MessageRule) over the chat's history. */
    fun visible(contactId: String): List<Message> {
        val chat = allowed.firstOrNull { it.id == contactId } ?: return emptyList()
        // v0.59 (issue #90): one entry per message id, whatever is stored, so the chat's list never sees an id twice.
        val history = messages.filter { it.chatId == contactId }.distinctBy { it.id }.sortedBy { it.at }
        return history.filter { MessageRule.isForKid(it, chat, history, kidNames()) }
    }

    fun unread(contactId: String): Int = visible(contactId).count { !it.fromKid && it.at > lastSeen.getOrDefault(contactId, 0L) }
    val lastSeen = mutableStateMapOf<String, Long>()

    /**
     * When the parent last wrote in each allowed chat from their phone (v0.40). Only the time, never what they
     * wrote: it closes the 24-hour window, so what the family says next to the parent stays private.
     */
    val parentWroteAt = mutableStateMapOf<String, Long>()
    fun parentWrote(chatId: String, at: Long) { if (at > (parentWroteAt[chatId] ?: 0L)) parentWroteAt[chatId] = at }

    /** Messages that arrived quietly during quiet hours and haven't been summed up yet. */
    var quietCount by mutableStateOf(0)

    /** Every message from the WhatsApp link comes in here (logic/Inbox.kt decides). Returns what happened. */
    /** v0.56: why [m] stayed with the parent (for the problem report), or null if it reaches the kid or isn't from an allowed chat. */
    fun heldReason(m: Message): app.oie.logic.MessageRule.Held? {
        val chat = allowed.firstOrNull { it.id == m.chatId } ?: return null
        if (chat.paused) return null
        return app.oie.logic.MessageRule.held(m, chat, messages.filter { it.chatId == m.chatId }, kidNames(), parentWroteAt[m.chatId])
    }

    /** v0.60: ids of messages deleted before they reached the tablet (the newest [REVOKED_KEPT], this session only). */
    private val revoked = LinkedHashSet<String>()
    private fun revokedEarly(id: String) { revoked += id; while (revoked.size > REVOKED_KEPT) revoked.remove(revoked.first()) }

    /** [caughtUp]: from WhatsApp's history after a new link (v0.61), so it isn't counted for the quiet-hours summary; [parentWrote] is then when the parent last wrote before it. */
    fun receive(m: Message, now: LocalDateTime = LocalDateTime.now(), caughtUp: Boolean = false, parentWrote: Long? = parentWroteAt[m.chatId]): app.oie.logic.Inbox.Decision {
        val history = messages.filter { it.chatId == m.chatId }
        // v0.59 (issue #90): WhatsApp can send the same message again (after a reconnect). It's kept once; the
        // second copy is dropped, so it isn't notified, downloaded or marked read twice either.
        if (m.kind != Kind.REACTION && history.any { it.id == m.id }) {
            if (!caughtUp) app.oie.data.Diagnostics.log("in: already have it, dropped")
            return app.oie.logic.Inbox.Decision.DROP
        }
        if (m.kind != Kind.DELETED && m.id in revoked) {
            app.oie.data.Diagnostics.log("in: deleted before it arrived, dropped")
            return app.oie.logic.Inbox.Decision.DROP
        }
        val d = app.oie.logic.Inbox.decide(m, allowed, history, kidNames(), quietPeriods, now, parentWrote)
        when (d) {
            // v0.60: a deletion for a message not here yet (it can arrive first, after the tablet was offline) is
            // remembered, so the message is dropped when it comes.
            app.oie.logic.Inbox.Decision.DROP -> if (m.kind == Kind.DELETED) m.replyTo?.let { revokedEarly(it) }
            app.oie.logic.Inbox.Decision.DELETE -> {
                val i = messages.indexOfFirst { it.id == m.replyTo }
                // v0.60: what the kid could see becomes "Mensagem apagada"; what they couldn't just goes, so a deletion
                // never shows that a message was there.
                val seen = i >= 0 && visible(messages[i].chatId).any { it.id == m.replyTo }
                if (i >= 0 && seen) messages[i] = messages[i].copy(kind = Kind.DELETED, text = "", media = null, sound = null, durationSec = 0, reactions = emptyMap())
                else if (i >= 0) messages.removeAt(i)
            }
            app.oie.logic.Inbox.Decision.QUIET -> { messages += m; if (!m.fromKid && !caughtUp) quietCount++ }
            app.oie.logic.Inbox.Decision.NOTIFY -> messages += m
        }
        return d
    }

    /** When quiet hours end, the quiet messages become one summary. Returns how many to announce (0 = nothing). */
    fun takeQuietSummary(now: LocalDateTime = LocalDateTime.now()): Int {
        if (quietCount == 0 || quietNow(now) != null) return 0
        return quietCount.also { quietCount = 0 }
    }

    companion object {
        /** New stickers waiting for the kid; older ones drop off. Saved ones stay. */
        const val NEW_STICKERS_MAX = 12
    }

    fun finishSetup() {
        route = Route.KidHome
        seedSampleChat()
    }

    /** Sample chats so the shell shows real states. One private message to the parent stays hidden by the rule. */
    private fun seedSampleChat() {
        if (messages.isNotEmpty() || allowed.none { it.id == "vovo" }) return
        val now = clock()
        val h = 60L * 60 * 1000
        messages += Message("p1", "vovo", false, now - 30 * h, Kind.TEXT, "Filha, me liga quando puder") // private: hidden
        messages += Message("s1", "vovo", false, now - 2 * h, Kind.TEXT, "$kidName, como foi a escola?")
        messages += Message("k1", "vovo", true, now - 90 * 60 * 1000, Kind.VOICE, durationSec = 12)
        messages += Message("s2", "vovo", false, now - 80 * 60 * 1000, Kind.VOICE, durationSec = 9)
        messages += Message("s3", "vovo", false, now - 20 * 60 * 1000, Kind.TEXT, "Que saudade. Domingo tem bolo aqui em casa.")
    }

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(("oie:" + s).toByteArray()).joinToString("") { "%02x".format(it) }
}

/** v0.60: how many early deletions are remembered. */
private const val REVOKED_KEPT = 500
