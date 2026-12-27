package app.oie.data

import androidx.compose.ui.graphics.toArgb
import android.content.Context
import android.os.Handler
import android.os.Looper
import app.oie.logic.Contact
import app.oie.logic.Kind
import java.io.File
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * The real WhatsApp link (link/, whatsmeow). It serves two things:
 *  - since v0.8, once the parent turns it on (AppState.realMode), the kid's side: it sends what the
 *    kid sends, at a person's pace (SendPace, rule L3) with one retry after a reconnect (L4), and
 *    hands every incoming message to RealInbox, then Inbox.decide (product law).
 * Everything it hears is handled on the main thread. The session lives in the app's private
 * no-backup storage and is deleted on Unlink (rule L8).
 */
class RealLink(private val context: Context, private val state: AppState) : oielink.Listener, WhatsAppLink {
    /** Notifications for the kid (set by the app). */
    var notifier: Notifier? = null
    /** Ids the tablet sent, so their echo from WhatsApp isn't shown twice. */
    private val ours = java.util.Collections.synchronizedSet(HashSet<String>())
    /** When sends went out (io thread only), for SendPace. */
    private val sentAt = ArrayList<Long>()
    /** Sends that failed while disconnected: retried once on the next "connected" (L4). */
    private val retryOnConnect = java.util.concurrent.ConcurrentLinkedQueue<app.oie.logic.Message>()

    /**
     * Runs link work off the main thread. An error there is written to the problem report and the
     * work stops; it never closes the app (v0.16: an uncaught error here crashed Oiê mid-link).
     */
    private fun bg(block: () -> Unit) = io.execute {
        try { block() } catch (e: Throwable) { Diagnostics.log("link: background error: ${e.javaClass.simpleName}: ${e.message}\n${e.stackTraceToString().take(1500)}") }
    }

    override val connected: Boolean get() = ls.status == LinkState.Status.Connected
    /** The parent's WhatsApp profile name (v0.34), to fill in setup's name field; null until it's known. */
    override val profileName: String? get() = runCatching { link?.ownName() }.getOrNull()?.ifBlank { null }
    override fun contacts(): List<Contact> = ls.available.toList()

    override fun send(message: app.oie.logic.Message) {
        ours += message.id
        // v0.29: the chat the kid just wrote to keeps (or gets) its bubble, silently.
        if (state.bubbleOn) main.post { state.reachable.firstOrNull { it.id == message.chatId }?.let { notifier?.keepChatBubble(message, it) } }
        bg { deliver(message, retried = false) }
    }

    private fun signed(text: String): String = app.oie.logic.Signature.sign(state.kidName, text, state.kidEmoji)

    /** When the kid's name last reached each chat (v0.39), for the name line before a voice note or a family sticker. */
    private val lastNamedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * v0.39: a voice note or a family sticker can't carry a caption, so the name goes alone just before it
     * ("😎*Tito*"), once per burst ([app.oie.logic.NameLine]). It keeps the pace like every send (L3), and its id
     * is ours, so its echo never shows on the tablet. If it fails, the message after it isn't sent either.
     */
    private fun sendNameLineIfNeeded(l: oielink.Link, m: app.oie.logic.Message, familySticker: Boolean) {
        if (!app.oie.logic.NameLine.needed(m.kind, familySticker, state.kidName, lastNamedAt[m.chatId], System.currentTimeMillis())) return
        val id = "3EB0" + java.util.UUID.randomUUID().toString().replace("-", "").take(18).uppercase()
        ours += id
        l.sendTextWithID(m.chatId, signed(""), "", id)
        val at = System.currentTimeMillis()
        sentAt += at
        lastNamedAt[m.chatId] = at
        Diagnostics.log("send name line: ok")
        val wait = app.oie.logic.SendPace.waitMs(sentAt, System.currentTimeMillis())
        if (wait > 0) Thread.sleep(wait)
    }

    /**
     * v0.47 (docs/flows/intro-message.md): before the kid's first message in a chat, Oiê introduces itself once, in the
     * owner's approved words. Its id is ours (the echo never shows), it keeps the pace like every send (L3), and the
     * chat is marked introduced only once it went. If it fails, the kid's message isn't sent either, so nothing goes
     * out unexplained; the retry tries both again.
     */
    private fun sendIntroIfNeeded(l: oielink.Link, m: app.oie.logic.Message) {
        val chat = state.allowed.firstOrNull { it.id == m.chatId } ?: return
        if (!state.introOn || chat.parentLine) return
        // v0.54: intros belong to the WhatsApp that sent them; on another one, every chat gets one again.
        val own = runCatching { l.ownChat() }.getOrDefault("")
        val changed = app.oie.logic.Intro.accountChanged(state.introducedBy, own)
        if (changed) main.post { state.introduced.clear(); state.introducedBy = own }
        val done = if (changed) emptySet() else state.introduced.toSet()
        if (!app.oie.logic.Intro.needed(state.introOn, chat, done)) return
        val tx = if (context.resources.configuration.locales[0].language == "en") app.oie.ui.text.En else app.oie.ui.text.Pt
        val kid = state.kidName.ifBlank { tx.theKid }; val parent = state.parentName
        val text = if (chat.isGroup) tx.introGroup(kid, parent) else tx.introPerson(kid, parent)
        val id = "3EB0" + java.util.UUID.randomUUID().toString().replace("-", "").take(18).uppercase()
        ours += id
        l.sendTextWithID(m.chatId, text, "", id)
        sentAt += System.currentTimeMillis()
        main.post { if (chat.id !in state.introduced) state.introduced += chat.id }
        Diagnostics.log("send intro: ok")
        val wait = app.oie.logic.SendPace.waitMs(sentAt, System.currentTimeMillis())
        if (wait > 0) Thread.sleep(wait)
    }

    private fun deliver(m: app.oie.logic.Message, retried: Boolean) {
        val wait = app.oie.logic.SendPace.waitMs(sentAt, System.currentTimeMillis())
        if (wait > 0) Thread.sleep(wait)
        val l = link
        val familySticker = m.kind == Kind.STICKER && m.media != null
        val err: Throwable? = if (l == null) IllegalStateException("not linked") else runCatching {
            sendIntroIfNeeded(l, m)
            sendNameLineIfNeeded(l, m, familySticker)
            when (m.kind) {
                // The kid writes from the parent's number, so the family sees who it is: "Tito: Oi, vó" (setup promises this).
                // v0.36: an answer to a status quotes it, in the poster's chat.
                Kind.TEXT -> if (m.statusQuote.isNotEmpty() && m.replyTo != null) l.sendStatusReply(m.sender.ifEmpty { m.chatId }, m.replyTo, signed(m.text), m.id)
                    else l.sendTextWithID(m.chatId, signed(m.text), m.replyTo ?: "", m.id)
                Kind.PHOTO -> l.sendImage(m.chatId, m.media?.let { Photos.openBytes(context, it) } ?: error("photo missing"), signed(""), m.id)
                // A family sticker the kid saved goes as a real WhatsApp sticker; Oiê's own go as pictures.
                Kind.STICKER -> if (m.media != null) {
                    l.sendSticker(m.chatId, Photos.openBytes(context, m.media) ?: error("sticker missing"), state.stickers.any { it.media == m.media && it.animated }, m.id)
                } else {
                    l.sendImage(m.chatId, Photos.stickerJpeg(context, app.oie.ui.kid.STICKERS[m.text] ?: error("sticker")), signed(""), m.id)
                }
                // v0.28: a video prepared on the tablet (720p at most), or a GIF in WhatsApp's form.
                Kind.VIDEO, Kind.GIF -> {
                    val bytes = m.media?.let { Photos.openBytes(context, it) } ?: error("video missing")
                    val meta = VideoPrep.meta(bytes)
                    l.sendVideo(m.chatId, bytes, m.durationSec.toLong(), meta.width.toLong(), meta.height.toLong(), meta.thumb,
                        m.kind == Kind.GIF, signed(""), m.id)
                }
                Kind.VOICE -> {
                    val bytes = m.media?.let { Photos.openBytes(context, it) } ?: error("voice missing")
                    Diagnostics.log("voice: ${Voice.mimetype(bytes).substringBefore(';')}, ${bytes.size / 1024} KB")
                    l.sendVoice(m.chatId, bytes, m.durationSec.toLong(), Voice.mimetype(bytes), m.id)
                }
                else -> error("not supported yet")
            }
            Unit
        }.exceptionOrNull()
        sentAt += System.currentTimeMillis()
        Diagnostics.log("send ${m.kind}${if (retried) " (retry)" else ""}: ${err?.let { "failed: ${it.message}" } ?: "ok"}")
        while (sentAt.size > app.oie.logic.SendPace.MAX_IN_WINDOW * 2) sentAt.removeAt(0)
        if (err == null) {
            if (app.oie.logic.NameLine.carriesName(m.kind, familySticker)) lastNamedAt[m.chatId] = System.currentTimeMillis()
            main.post { state.failed.remove(m.id); state.heard(listOf(m.id), app.oie.logic.Receipt.SENT) }
            // v0.35: on the line to the parent, the chat marks itself unread on the parent's phone (WhatsApp never
            // notifies an account of its own messages). Nothing is sent to anyone; a failure doesn't touch the message.
            // v0.41: only if the parent turned it on (an action no official client takes; low-risk pass).
            if (state.markUnreadOn && state.allowed.any { it.parentLine && it.id == m.chatId }) {
                val r = runCatching { l?.markUnread(m.chatId, m.id, System.currentTimeMillis()) }
                Diagnostics.log("parent line: marked unread ${r.exceptionOrNull()?.let { "failed: ${it.message}" } ?: "ok"}")
            }
            return
        }
        val wasDown = !connected || l == null
        if (!retried && wasDown) retryOnConnect += m else main.post { if (m.id !in state.failed) state.failed += m.id }
    }
    private val db = File(context.noBackupFilesDir, "whatsapp-link.db")
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var link: oielink.Link? = null
    private val ls get() = state.linkState

    /** Connects (showing a QR the first time). Called when the parent starts the test and whenever the app opens while it's on. */
    fun start() {
        if (ls.status is LinkState.Status.Banned) return // L9: never retry around a ban
        // v0.20: a QR on screen is a link in progress; coming back to the app (or turning the tablet) must not restart it.
        if (ls.status is LinkState.Status.Qr && link != null) return
        // v0.14: after WhatsApp logged the tablet out, the old connection is spent; start a fresh one (a new QR).
        val fresh = ls.status == LinkState.Status.LoggedOut
        val shown = ls.status == LinkState.Status.Connected
        val asked = pairing
        // v0.20: keep "connected" on screen while checking; only a real reconnect shows "connecting".
        if (!shown) { ls.status = LinkState.Status.Connecting; if (ls.downSince == 0L) ls.downSince = state.clock() }
        bg {
            if (fresh) { runCatching { link?.disconnect() }; link = null; Diagnostics.log("link: starting fresh after a logout") }
            val l = try {
                link ?: oielink.Oielink.open(db.path, this).also { link = it }
            } catch (e: Throwable) {
                // The library can't run here (a tablet it wasn't built for, such as an x86 emulator).
                Diagnostics.log("link: can't open: ${e.javaClass.simpleName}: ${e.message}")
                main.post { ls.status = LinkState.Status.Unavailable }
                return@bg
            }
            // v0.61: a new link (a QR) starts only when the parent asks for one. Coming back by itself, a tablet
            // WhatsApp removed says so and waits, instead of asking WhatsApp for codes nobody will scan.
            if (!asked && !l.paired()) { main.post { ls.status = LinkState.Status.LoggedOut }; return@bg }
            // v0.20: an up connection is left alone. Asking it to connect again answered "already
            // connected", which read as a failure: the tablet said "disconnected" while WhatsApp showed it connected.
            when (app.oie.logic.LinkStart.decide(banned = false, connectedShown = shown, socketUp = !fresh && runCatching { l.isConnected }.getOrDefault(false))) {
                app.oie.logic.LinkStart.Do.NOTHING -> { runCatching { l.setReadOnly(!state.realMode) }; return@bg }
                app.oie.logic.LinkStart.Do.MARK_CONNECTED -> {
                    runCatching { l.setReadOnly(!state.realMode) }
                    Diagnostics.log("link: already connected")
                    main.post { if (ls.status == LinkState.Status.Connecting || ls.status == LinkState.Status.Disconnected) ls.status = LinkState.Status.Connected; loadContacts() }
                    return@bg
                }
                app.oie.logic.LinkStart.Do.CONNECT -> {}
            }
            try {
                l.setReadOnly(!state.realMode)
                val catching = !l.paired() && prepareCatchUp(l)
                main.post { catchUpWanted = catching }
                l.connect()
            } catch (e: Throwable) {
                // No network, or WhatsApp refused: say disconnected, and LinkService tries again when the network returns.
                Diagnostics.log("link: connect failed: ${e.message}")
                main.post { ls.status = LinkState.Status.Disconnected }
            }
        }
    }

    /** The parent starts the test or links for real: the link listens from now on, in the background too (LinkService). */
    fun turnOn() { pairing = true; ls.on = true; LinkService.start(context); KeepLinkJob.schedule(context) }

    /** The parent turns the kid's side to the real WhatsApp (Conexão or setup): sending is allowed from now on. */
    fun goReal() {
        state.goReal()
        bg { runCatching { link?.setReadOnly(false) } }
    }

    /** After a network drop: connect again, unless the parent stopped the test or WhatsApp banned the number. */
    fun reconnectIfDropped() {
        main.post {
            // v0.61: "connecting" for minutes is a drop too: whatsmeow gave up before it ever got in.
            val stuck = ls.status == LinkState.Status.Connecting && ls.downSince > 0 && state.clock() - ls.downSince > STUCK_MS
            if (ls.on && (ls.status == LinkState.Status.Disconnected || ls.status == LinkState.Status.Off || stuck)) start()
        }
    }

    /** v0.61: notes that the link is up, for a later catch-up; at most every [app.oie.logic.CatchUp.NOTE_EVERY_MS]. */
    fun noteOnline() {
        val now = state.clock()
        if (connected && now - state.lastOnlineAt >= app.oie.logic.CatchUp.NOTE_EVERY_MS) state.lastOnlineAt = now
    }

    /** The next pairing should catch up (set as it starts, used when it's paired). */
    private var catchUpWanted = false
    /** The parent asked for a new link (v0.61); until it's paired, refused, or stopped. */
    private var pairing = false

    /**
     * v0.61 (docs/flows/staying-connected.md): before a new link, tells the link what to take from WhatsApp's
     * history: the kid's chats, since the tablet was last connected, if it's the same WhatsApp. False = nothing.
     */
    private fun prepareCatchUp(l: oielink.Link): Boolean {
        val own = state.linkedAs.ifEmpty { state.introducedBy }
        val since = if (own.isEmpty()) 0L else app.oie.logic.CatchUp.since(state.lastOnlineAt, state.messages.toList().maxOfOrNull { it.at } ?: 0L, state.clock())
        val chats = state.allowed.toList().filter { !it.paused }.joinToString(",") { it.id }
        l.setCatchUp(since, own, chats)
        if (since > 0) Diagnostics.log("catch up: asking for the last ${(state.clock() - since) / 86_400_000L} days")
        return since > 0
    }

    /** History downloads have their own thread, so the kid's sends never wait behind them. */
    private val oldMedia = Executors.newSingleThreadExecutor()

    /**
     * v0.61: what WhatsApp sent of the days without a link, oldest first. Same gate as a live message, with
     * three differences: nothing in it is acted on (commands, cards, stickers for the kid), nothing is notified
     * or marked read, and the rule uses when the parent had written at that point.
     */
    private fun catchUp(a: org.json.JSONArray) {
        ls.catchingUpSince = 0L
        val kidIds = state.messages.mapTo(HashSet()) { it.id }
        val writes = HashMap<String, MutableList<Long>>()
        var new = 0; var held = 0
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val kind = runCatching { Kind.valueOf(o.optString("kind")) }.getOrNull() ?: continue
            val id = o.optString("id"); val chat = o.optString("chat"); val alt = o.optString("chatAlt").ifEmpty { null }
            val fromMe = o.optBoolean("fromMe"); val text = o.optString("text"); val at = o.optLong("at")
            if (kind == Kind.REACTION || o.optBoolean("status")) continue
            if (fromMe && app.oie.logic.ParentCommand.parse(text, state.kidNames()) != null) continue
            if (o.optBoolean("selfChat") && state.allowed.none { it.parentLine && (it.id == chat || it.id == alt) }) continue
            app.oie.logic.RealInbox.parentWriting(id, chat, alt, fromMe, ours, state.allowed, kidIds, text, signed(""))
                ?.let { writes.getOrPut(it) { mutableListOf() } += at }
            val m = app.oie.logic.RealInbox.toMessage(
                id, chat, alt, fromMe, ours, state.allowed, at, kind, text, o.optString("replyTo").ifEmpty { null },
                o.optInt("durationSec"), o.optLong("size"), kidIds = kidIds, kidTag = signed(""),
            )?.copy(sender = o.optString("sender"), senderAlt = o.optString("senderAlt"), senderName = o.optString("senderName")) ?: continue
            if (id in kidIds) continue
            val d = state.receive(m, caughtUp = true, parentWrote = app.oie.logic.CatchUp.parentWroteBefore(at, state.parentWroteAt[m.chatId], writes[m.chatId].orEmpty()))
            if (d != app.oie.logic.Inbox.Decision.NOTIFY && d != app.oie.logic.Inbox.Decision.QUIET) { held++; continue }
            new++
            if (app.oie.logic.Moving.download(kind, m.size)) {
                fetchMedia(oldMedia, m.id, kind)
                if (o.optBoolean("soundSticker")) fetchSound(oldMedia, m.id)
            }
        }
        writes.forEach { (chat, times) -> state.parentWrote(chat, times.max()) }
        Diagnostics.log("catch up: ${a.length()} came, $new new for the kid, $held stayed with the parent")
    }

    /** v0.62: a sticker's sound, sealed next to it; "Com som" shows once it's here. */
    private fun fetchSound(on: java.util.concurrent.Executor, id: String) = on.execute {
        runCatching {
            val bytes = link?.download(id + oielink.Oielink.SoundSuffix) ?: return@execute
            Diagnostics.log("sticker sound: ${bytes.size / 1024} KB")
            val name = Photos.keepBytes(context, bytes)
            main.post {
                val i = state.messages.indexOfFirst { it.id == id && it.kind == Kind.STICKER }
                if (i >= 0) state.messages[i] = state.messages[i].copy(sound = name) else Photos.forget(context, name)
            }
        }.onFailure { Diagnostics.log("sticker sound: couldn't get it (${it.message})") }
    }

    /** Downloads a message's file and puts it in its bubble; the file goes if the message is gone. */
    private fun fetchMedia(on: java.util.concurrent.Executor, id: String, kind: Kind) = on.execute {
        runCatching {
            val bytes = link?.download(id) ?: return@execute
            if (kind == Kind.STICKER) Diagnostics.log("sticker: ${app.oie.logic.Moving.kindOf(bytes)}")
            val name = Photos.keepBytes(context, bytes)
            main.post {
                val i = state.messages.indexOfFirst { it.id == id }
                if (i >= 0) state.messages[i] = state.messages[i].copy(media = name) else Photos.forget(context, name)
            }
        }.onFailure { Diagnostics.log("media: couldn't get a ${kind.name.lowercase()} (${it.message})") }
    }

    /**
     * Esqueci o PIN (v0.34, docs/flows/parent-setup-link.md): remembers which WhatsApp the tablet is linked
     * to, logs the tablet out, and starts a fresh link (a new QR). The kid's contacts and chats stay; only
     * the session is replaced. The parent proves it's them by linking the same WhatsApp again.
     */
    fun relinkForPin() {
        val before = ls.status
        ls.status = LinkState.Status.Connecting
        ls.pairFailed = false
        bg {
            val own = runCatching { link?.ownChat() }.getOrNull().orEmpty()
            // v0.34 audit round 2: without knowing which WhatsApp it is now, the same account couldn't be told
            // apart from another one, and the kid's chats would be wiped. So nothing is undone; the parent tries again.
            if (own.isEmpty()) { main.post { ls.status = before; ls.pairFailed = true }; return@bg }
            runCatching { link?.unlink() }
            link = null
            listOf(db, File(db.path + "-wal"), File(db.path + "-shm")).forEach { it.delete() }
            Diagnostics.log("pin reset: relinking")
            // v0.54: a new link, so every chat gets the intro again.
            main.post { state.pinResetFrom = own; state.forgetIntros(); ls.clear(); turnOn(); start() }
        }
    }

    /** The WhatsApp the tablet is linked to now (its own chat id), on the main thread; "" if unknown. */
    fun ownChat(done: (String) -> Unit) {
        bg { val o = runCatching { link?.ownChat() }.getOrNull().orEmpty(); main.post { done(o) } }
    }

    /** Looks a phone number up on WhatsApp, for "Adicionar pelo número". Calls back on the main thread with the chat id, "" if it isn't on WhatsApp, or null on an error. */
    fun lookUp(phone: String, done: (String?) -> Unit) {
        bg {
            val r = runCatching { link?.lookUp(phone) }.getOrNull()
            main.post { done(r) }
        }
    }

    fun stop() {
        pairing = false
        bg { runCatching { link?.disconnect() } }
        if (ls.status !is LinkState.Status.Banned) ls.status = LinkState.Status.Off
    }

    /** Logs out of WhatsApp and deletes the session and the test from the tablet. */
    fun unlink() {
        // v0.54: the next link (the same WhatsApp or another parent's) introduces Oiê again in every chat.
        state.forgetIntros()
        bg {
            runCatching { link?.unlink() }
            link = null
            listOf(db, File(db.path + "-wal"), File(db.path + "-shm")).forEach { it.delete() }
        }
        ls.clear()
        LinkService.stop(context)
        KeepLinkJob.cancel(context)
    }

    /** Reloads the parent's contacts (Contatos calls it when it opens; the link calls it as they arrive). */
    fun loadContacts() {
        bg {
            val list = app.oie.logic.ContactsJson.parse(runCatching { link?.contacts() }.getOrNull())
            main.post { ls.available.clear(); ls.available.addAll(list) }
        }
    }

    /** The kid's side: RealInbox first (allowed chats only, never the parent's own), then Inbox.decide. */
    private fun receiveForKid(o: JSONObject) {
        val kind = runCatching { Kind.valueOf(o.optString("kind")) }.getOrDefault(Kind.UNSUPPORTED)
        // v0.36: a family member's status goes its own way (never a chat message, never a command).
        if (o.optBoolean("status")) { statusIn(o, kind); return }
        if (kind == Kind.TEXT && command(o)) return
        if (contactCard(o)) return
        if (kind == Kind.REACTION) { reaction(o); return }
        // v0.10: a sticker the parent sends to their own chat is offered to the kid. Only stickers:
        // nothing else from that chat is read into Oiê.
        if (o.optBoolean("selfChat")) {
            if (kind == Kind.STICKER) offerSticker(o.optString("id"), o.optBoolean("animated"), o.optLong("at"))
            // v0.30: when the parent's own chat is the line to the kid (WhatsApp refused the group), it goes on
            // through the usual gate, where only replies and the kid's name pass. Otherwise nothing else is read.
            val chat = o.optString("chat"); val alt = o.optString("chatAlt")
            if (state.allowed.none { it.parentLine && (it.id == chat || it.id == alt) }) return
        }
        // v0.40: the parent wrote in this chat from their phone, so the window closes (only the time is kept).
        if (kind != Kind.REACTION) app.oie.logic.RealInbox.parentWriting(
            o.optString("id"), o.optString("chat"), o.optString("chatAlt").ifEmpty { null }, o.optBoolean("fromMe"), ours,
            state.allowed, state.messages.mapTo(HashSet()) { it.id }, o.optString("text"), signed(""),
        )?.let { state.parentWrote(it, o.optLong("at")) }
        val m = app.oie.logic.RealInbox.toMessage(
            o.optString("id"), o.optString("chat"), o.optString("chatAlt").ifEmpty { null }, o.optBoolean("fromMe"), ours,
            state.allowed, o.optLong("at"), kind, o.optString("text"), o.optString("replyTo").ifEmpty { null }, o.optInt("durationSec"), o.optLong("size"),
            kidIds = state.messages.mapTo(HashSet()) { it.id }, kidTag = signed(""),
        )?.copy(sender = o.optString("sender"), senderAlt = o.optString("senderAlt"), senderName = o.optString("senderName")) ?: return
        // v0.56: before deciding, note why a message would stay with the parent (the reason only, never the text), so
        // the problem report can tell "held because the parent wrote" from "never arrived".
        state.heldReason(m)?.let { Diagnostics.log("in: held (${it.name.lowercase()})") }
        // v0.60: what showed as "só abre no WhatsApp", by kind only (never content), to find what else to show.
        if (kind == Kind.UNSUPPORTED) Diagnostics.log("in: only in WhatsApp (${o.optString("what").ifEmpty { "?" }})")
        val d = state.receive(m)
        // v0.29: with "Bolha na tela" on, the notification is also that chat's bubble.
        if (d == app.oie.logic.Inbox.Decision.NOTIFY) state.allowed.firstOrNull { it.id == m.chatId }?.let {
            val who = if (it.isGroup && !it.parentLine) app.oie.logic.GroupSender.of(m, state.allowed, state.parentName).name else ""
            notifier?.message(m, it, state.bubbleOn, who)
        }
        val kept = d == app.oie.logic.Inbox.Decision.NOTIFY || d == app.oie.logic.Inbox.Decision.QUIET
        // v0.55: what reached the kid is marked read on the parent's WhatsApp, so the parent's phone isn't notified
        // of messages that aren't for them (ReadMark). WhatsApp's own receipt, on the background thread.
        if (app.oie.logic.ReadMark.should(state.markReadOn, d, state.allowed.firstOrNull { it.id == m.chatId }, m)) {
            val chat = o.optString("chat"); val sender = o.optString("sender"); val at = o.optLong("at")
            bg {
                val r = runCatching { link?.markChatRead(chat, sender, m.id, if (at > 0) at else System.currentTimeMillis()) }
                Diagnostics.log("mark read: ${if (r.isSuccess) "ok" else r.exceptionOrNull()?.javaClass?.simpleName}")
            }
        }
        // v0.27: videos and GIFs too; a video over the limit stays in WhatsApp (the chat says so).
        if (kept && app.oie.logic.Moving.download(kind, o.optLong("size"))) {
            fetchMedia(io, m.id, kind)
            if (o.optBoolean("soundSticker")) fetchSound(io, m.id)
        }
    }

    /**
     * The parent tapped "Criar conversa com Tito" (v0.30, decision 0007): a WhatsApp group with only the
     * parent, named after the kid, added to the kid's contacts as the parent. If WhatsApp refuses it, the
     * parent's own chat becomes the line. [done] gets true for the group, false for the fallback, null
     * when it couldn't be done (not linked or connected).
     */
    fun createParentLine(done: (Boolean?) -> Unit) {
        val kid = state.kidName.ifBlank { "Oiê" }
        bg {
            val l = link
            if (l == null || ls.status != LinkState.Status.Connected) { main.post { done(null) }; return@bg }
            val group = runCatching { l.createParentLine(kid) }
                .onFailure { Diagnostics.log("parent line: the group was refused (${it.message})") }.getOrNull()
            val own = runCatching { l.ownChat() }.getOrDefault("")
            val id = group?.takeIf { it.isNotEmpty() } ?: own.takeIf { it.isNotEmpty() }
            if (id == null) { main.post { done(null) }; return@bg }
            runCatching { l.setParentLine(id) }
            Diagnostics.log("parent line: ${if (group != null) "group" else "own chat"}")
            main.post {
                state.allowed.removeAll { it.parentLine }
                state.allowed.add(0, app.oie.logic.Contact(id, state.parentName.ifBlank { kid }, isGroup = group != null, parentLine = true))
                refreshPhotos()
                done(group != null)
            }
        }
    }

    /** Profile pictures are fetched on their own thread, so a check never delays a message (v0.26). */
    private val pictures = Executors.newSingleThreadExecutor()
    @Volatile private var checkingPictures = false

    /**
     * Checks the allowed contacts' WhatsApp profile pictures that are due (at most once a day each,
     * one at a time), keeps new ones sealed on the tablet, and deletes pictures no contact uses
     * (docs/flows/contacts-quiet-hours.md, v0.26). Only allowed contacts are ever looked up.
     */
    fun refreshPhotos() {
        main.post {
            if (checkingPictures || link == null || !state.realMode) return@post
            val due = state.allowed.filter { app.oie.logic.ProfilePicture.due(it, state.clock()) }
            if (due.isEmpty()) return@post
            checkingPictures = true
            pictures.execute {
                var changed = 0
                for (c in due) {
                    // The line to the parent (v0.30) shows the parent's own picture, not the group's.
                    val whose = if (c.parentLine) link?.ownChat()?.takeIf { it.isNotEmpty() } ?: c.id else c.id
                    val a = app.oie.logic.ProfilePicture.parse(runCatching { link?.picture(whose, c.photoId) }.getOrNull()) ?: continue
                    val stored = a.jpeg?.let { runCatching { Photos.keepBytes(context, it, Photos.AVATAR) }.getOrNull() }
                    if (a.state != app.oie.logic.ProfilePicture.State.SAME) changed++
                    main.post {
                        val i = state.allowed.indexOfFirst { it.id == c.id }
                        if (i < 0) stored?.let { Photos.forget(context, it) }
                        else state.allowed[i] = app.oie.logic.ProfilePicture.apply(state.allowed[i], a, stored, state.clock())
                    }
                    Thread.sleep(PICTURE_GAP_MS)
                }
                Diagnostics.log("pictures: checked ${due.size}, changed $changed")
                main.post {
                    checkingPictures = false
                    Photos.forgetAvatarsExcept(context, state.allowed.map { it.photo }.filter { it.isNotEmpty() }.toSet())
                }
            }
        }
    }

    /** Command ids already acted on, so a redelivery doesn't answer twice. */
    private val commandsDone = java.util.LinkedHashSet<String>()

    /**
     * A command from the parent's own WhatsApp ("/Tito parar", docs/flows/parent-commands.md, v0.21).
     * Only "from me": anyone else's "/Tito" is an ordinary message. Acts on the chat it was typed in;
     * the answer goes to the parent's own chat. Returns true when the message was a command (never
     * stored, never shown to the kid).
     */
    /** v0.43: until when a contact card shared in the parent's own chat is added ("/Tito adicionar", then the card). */
    private var cardsUntil = 0L

    /**
     * v0.43: a contact card the parent shared in their own chat, within 10 minutes of "/Tito adicionar". Each card's
     * person is added (or resumed) and Oiê answers per card. A card at any other time is ignored, never added.
     */
    private fun contactCard(o: JSONObject): Boolean {
        if (o.optString("kind") != "CONTACT" || !o.optBoolean("selfChat") || !o.optBoolean("fromMe")) return false
        val id = o.optString("id")
        if (id in ours || !commandsDone.add(id)) return true
        if (state.clock() > cardsUntil) { Diagnostics.log("command: contact card without adicionar, ignored"); return true }
        val tx = if (context.resources.configuration.locales[0].language == "en") app.oie.ui.text.En else app.oie.ui.text.Pt
        val kid = state.kidName.ifBlank { tx.theKid }
        app.oie.logic.VCard.parse(o.optString("text")).forEach { card ->
            val r = app.oie.logic.ParentCommand.addCard(card, state.allowed.toList())
            if (r.allowed != state.allowed.toList()) { state.allowed.clear(); state.allowed.addAll(r.allowed); refreshPhotos() }
            Diagnostics.log("command: card → ${r.outcome.name.lowercase()}")
            val name = r.contact?.name ?: card.name
            noteToSelf(when (r.outcome) {
                app.oie.logic.ParentCommand.Outcome.ADDED -> tx.cmdAdded(name, kid, false)
                app.oie.logic.ParentCommand.Outcome.RESUMED -> tx.cmdResumed(name, kid)
                app.oie.logic.ParentCommand.Outcome.ALREADY_IN -> tx.cmdAlready(name, kid)
                else -> tx.cmdNoWhatsApp(name, kid)
            })
        }
        return true
    }

    private fun command(o: JSONObject): Boolean {
        if (!o.optBoolean("fromMe")) return false
        val id = o.optString("id")
        if (id in ours) return false
        val p = app.oie.logic.ParentCommand.parse(o.optString("text"), state.kidNames()) ?: return false
        if (!commandsDone.add(id)) return true
        while (commandsDone.size > 100) commandsDone.remove(commandsDone.first())
        if (!app.oie.logic.ParentCommand.fresh(o.optLong("at"), state.clock())) { Diagnostics.log("command: too old, ignored"); return true }
        val chat = o.optString("chat"); val alt = o.optString("chatAlt").ifEmpty { null }
        val ids = listOfNotNull(chat, alt)
        // The chat as a new contact (for "adicionar"): from the WhatsApp list when it's there, else its number.
        val known = state.wa.contacts().firstOrNull { it.id in ids }
        val pn = ids.firstOrNull { it.endsWith("@s.whatsapp.net") }
        val candidate = known ?: app.oie.logic.Contact(
            pn ?: chat, app.oie.logic.ContactNames.display(pn?.substringBefore('@') ?: "").ifEmpty { chat.substringBefore('@') },
            isGroup = chat.endsWith("@g.us"),
        )
        val r = app.oie.logic.ParentCommand.apply(p.action, ids, o.optBoolean("selfChat"), candidate, state.allowed.toList(), p.arg)
        if (r.allowed != state.allowed.toList()) { state.allowed.clear(); state.allowed.addAll(r.allowed); refreshPhotos() }
        Diagnostics.log("command: ${p.action.name.lowercase()} → ${r.outcome.name.lowercase()}")
        val tx = if (context.resources.configuration.locales[0].language == "en") app.oie.ui.text.En else app.oie.ui.text.Pt
        val kid = state.kidName.ifBlank { p.name }
        val cmd = "/" + p.name
        val name = (r.contact ?: candidate).name
        val here = when {
            o.optBoolean("selfChat") -> null
            r.contact == null -> tx.cmdHereNotIn(kid)
            r.contact.paused -> tx.cmdHerePaused(name, kid)
            else -> tx.cmdHereReceives(name, kid)
        }
        val answer = when (r.outcome) {
            app.oie.logic.ParentCommand.Outcome.HELP -> tx.cmdHelp(kid, cmd, here)
            app.oie.logic.ParentCommand.Outcome.UNKNOWN -> tx.cmdUnknown(p.word, kid, cmd)
            app.oie.logic.ParentCommand.Outcome.PAUSED -> tx.cmdPaused(name, kid, cmd)
            app.oie.logic.ParentCommand.Outcome.RESUMED -> tx.cmdResumed(name, kid)
            app.oie.logic.ParentCommand.Outcome.ADDED -> tx.cmdAdded(name, kid, candidate.isGroup)
            app.oie.logic.ParentCommand.Outcome.ALREADY_IN -> tx.cmdAlready(name, kid)
            app.oie.logic.ParentCommand.Outcome.REMOVED -> tx.cmdRemoved(name, kid)
            app.oie.logic.ParentCommand.Outcome.NOT_IN_LIST -> tx.cmdNotIn(kid, cmd)
            app.oie.logic.ParentCommand.Outcome.OWN_CHAT -> tx.cmdOwnChat(kid, cmd)
            // v0.43: from the parent's own chat.
            app.oie.logic.ParentCommand.Outcome.LIST -> tx.cmdList(kid, cmd, app.oie.logic.ParentCommand.numbered(state.allowed).mapIndexed { i, c ->
                tx.cmdListLine(i + 1, c.name, c.isGroup, c.paused, c.showWholeGroup, kid) })
            app.oie.logic.ParentCommand.Outcome.KIDS_OWN_ON -> tx.cmdKidsOwnOn(name, kid)
            app.oie.logic.ParentCommand.Outcome.KIDS_OWN_OFF -> tx.cmdKidsOwnOff(name, kid)
            app.oie.logic.ParentCommand.Outcome.QUIET_ON -> { state.quietManual = true; tx.cmdQuietOn(kid, cmd) }
            app.oie.logic.ParentCommand.Outcome.QUIET_OFF -> { state.quietManual = false; tx.cmdQuietOff(kid) }
            app.oie.logic.ParentCommand.Outcome.SEND_CARD -> { cardsUntil = state.clock() + app.oie.logic.ParentCommand.CARD_WINDOW_MS; tx.cmdSendCard(kid) }
            app.oie.logic.ParentCommand.Outcome.NEED_WHO -> tx.cmdNeedWho(kid, cmd, p.word)
            app.oie.logic.ParentCommand.Outcome.NO_SUCH -> tx.cmdNoSuch(p.arg, cmd)
            app.oie.logic.ParentCommand.Outcome.NO_WHATSAPP -> tx.cmdNoWhatsApp(name, kid)
        }
        noteToSelf(answer)
        return true
    }

    /**
     * The kid's reaction (v0.33), at a person's pace like every send (L3). Its id is ours, so its echo is
     * ignored. A reaction that fails isn't retried: it's small, and the kid sees it on the tablet anyway.
     */
    override fun react(target: app.oie.logic.Message, emoji: String) {
        val id = "r${System.nanoTime()}"
        ours += id
        bg {
            val wait = app.oie.logic.SendPace.waitMs(sentAt, System.currentTimeMillis())
            if (wait > 0) Thread.sleep(wait)
            val sender = if (target.fromKid) "" else target.sender
            val r = runCatching { link?.sendReaction(target.chatId, target.id, sender, emoji, id) ?: error("not linked") }
            sentAt += System.currentTimeMillis()
            Diagnostics.log("send reaction: ${r.exceptionOrNull()?.let { "failed: ${it.message}" } ?: "ok"}")
        }
    }

    /** Oiê's answer in the parent's own chat, at a person's pace like every send (rules L2, L3). */
    private fun noteToSelf(text: String) {
        bg {
            val wait = app.oie.logic.SendPace.waitMs(sentAt, System.currentTimeMillis())
            if (wait > 0) Thread.sleep(wait)
            val r = runCatching { link?.sendSelfNote(text) }
            r.getOrNull()?.let { ours += it }
            sentAt += System.currentTimeMillis()
            Diagnostics.log("send answer: ${r.exceptionOrNull()?.let { "failed: ${it.message}" } ?: "ok"}")
        }
    }

    /**
     * A family member's status (v0.36, docs/flows/statuses.md): kept only by AppState's rules (statuses on,
     * an allowed person, after the link, alive); its picture or video is fetched like a message's. A
     * status its owner deleted goes from the tablet.
     */
    private fun statusIn(o: JSONObject, kind: Kind) {
        if (!state.statusesOn) return
        val chat = o.optString("chat"); val alt = o.optString("chatAlt")
        val c = state.allowed.firstOrNull { it.id == chat || (alt.isNotEmpty() && it.id == alt) } ?: return
        if (kind == Kind.DELETED) { state.removeStatus(o.optString("replyTo"))?.let { Photos.forget(context, it) }; return }
        val s = app.oie.logic.Status(o.optString("id"), c.id, chat, o.optLong("at"), kind, o.optString("text"),
            size = o.optLong("size"), durationSec = o.optInt("durationSec"))
        if (!state.receiveStatus(s)) return
        Diagnostics.log("status: ${kind.name.lowercase()}")
        if (app.oie.logic.Moving.download(kind, s.size)) bg {
            val bytes = runCatching { link?.download(s.id) }.getOrNull() ?: return@bg
            val name = Photos.keepBytes(context, bytes)
            main.post {
                val i = state.statuses.indexOfFirst { it.id == s.id }
                if (i >= 0) state.statuses[i] = state.statuses[i].copy(media = name) else Photos.forget(context, name)
            }
        }
    }

    /** The poster sees it viewed, as the parent's account (the owner's choice). A receipt, not a message. */
    override fun markStatusViewed(status: app.oie.logic.Status) {
        bg {
            val r = runCatching { link?.markStatusViewed(status.poster, status.id, System.currentTimeMillis()) }
            r.exceptionOrNull()?.let { Diagnostics.log("status viewed: failed: ${it.message}") }
        }
    }

    /**
     * v0.37: the kid's status, to [Status.audience] only (the link refuses an empty list, so it can't reach the
     * parent's whole status audience), signed with the kid's name, at a person's pace (L3). A text goes on the
     * `selected` ground with `ink`, as the tablet shows it.
     */
    override fun postStatus(status: app.oie.logic.Status) {
        ours += status.id
        bg {
            val wait = app.oie.logic.SendPace.waitMs(sentAt, System.currentTimeMillis())
            if (wait > 0) Thread.sleep(wait)
            val who = status.audience.joinToString(",")
            val r = runCatching {
                val l = link ?: error("not linked")
                when (status.kind) {
                    Kind.TEXT -> l.postStatusText(who, signed(status.text),
                        app.oie.ui.theme.OTokens.Light.selected.toArgb().toLong() and 0xFFFFFFFFL,
                        app.oie.ui.theme.OTokens.Light.ink.toArgb().toLong() and 0xFFFFFFFFL, status.id)
                    Kind.PHOTO -> l.postStatusImage(who, status.media?.let { Photos.openBytes(context, it) } ?: error("photo missing"), signed(""), status.id)
                    Kind.VIDEO -> {
                        val bytes = status.media?.let { Photos.openBytes(context, it) } ?: error("video missing")
                        val meta = VideoPrep.meta(bytes)
                        l.postStatusVideo(who, bytes, status.durationSec.toLong(), meta.width.toLong(), meta.height.toLong(), meta.thumb, signed(""), status.id)
                    }
                    else -> error("not a status")
                }
            }
            sentAt += System.currentTimeMillis()
            Diagnostics.log("post status ${status.kind} to ${status.audience.size}: ${r.exceptionOrNull()?.let { "failed: ${it.message}" } ?: "ok"}")
            main.post { state.statusPosted(status.id, r.isSuccess) }
        }
    }

    /** v0.37: "Apagar para todos": the status taken back from the same people. */
    override fun deleteStatus(status: app.oie.logic.Status) {
        bg {
            val r = runCatching { link?.deleteStatus(status.audience.joinToString(","), status.id) ?: error("not linked") }
            Diagnostics.log("delete status: ${r.exceptionOrNull()?.let { "failed: ${it.message}" } ?: "ok"}")
        }
    }

    /** The kid's reaction to a status: to the poster's own chat, at a person's pace (L3). */
    override fun reactToStatus(status: app.oie.logic.Status, emoji: String) {
        val id = "r${System.nanoTime()}"
        ours += id
        bg {
            val wait = app.oie.logic.SendPace.waitMs(sentAt, System.currentTimeMillis())
            if (wait > 0) Thread.sleep(wait)
            val r = runCatching { link?.sendStatusReaction(status.poster, status.id, emoji, id) ?: error("not linked") }
            sentAt += System.currentTimeMillis()
            Diagnostics.log("send status reaction: ${r.exceptionOrNull()?.let { "failed: ${it.message}" } ?: "ok"}")
        }
    }

    /**
     * A reaction from the family (v0.33): only in an allowed chat, only on a message the kid has. The
     * parent's own reactions from their phone stay private, like their messages (the line to the parent
     * is the one place where "from me" is the parent talking to the kid).
     */
    private fun reaction(o: JSONObject) {
        val id = o.optString("id")
        if (id in ours) return
        val chat = o.optString("chat"); val alt = o.optString("chatAlt")
        val c = state.allowed.firstOrNull { it.id == chat || (alt.isNotEmpty() && it.id == alt) } ?: return
        if (o.optBoolean("fromMe") && !c.parentLine) return
        val who = o.optString("sender").ifEmpty { c.id }
        state.reacted(o.optString("replyTo"), c.id, who, o.optString("text"))
    }

    private fun offerSticker(id: String, animated: Boolean, at: Long) {
        bg {
            val bytes = runCatching { link?.download(id) }.getOrNull() ?: return@bg
            val name = Photos.keepBytes(context, bytes)
            main.post { state.offerSticker(app.oie.logic.FamilySticker(id, name, animated, saved = false, at = at)).forEach { Photos.forget(context, it) } }
        }
    }


    override fun onEvent(kind: String, payload: String) {
        val o = runCatching { JSONObject(payload) }.getOrDefault(JSONObject())
        // The problem report: the library's warnings, errors and panics, and every change of the link's state.
        when (kind) {
            "log" -> { Diagnostics.log("wa ${o.optString("level")}: ${o.optString("msg")}"); return }
            "message", "qr", "contactsChanged", "receipt", "history" -> {}
            else -> Diagnostics.log("link: $kind ${o.toString().takeIf { it != "{}" } ?: ""}")
        }
        main.post {
            when (kind) {
                "qr" -> { ls.status = LinkState.Status.Qr(o.optString("code")); ls.pairFailed = false }
                "paired", "connected" -> {
                    // A fresh pairing starts the contact list from nothing (v0.17).
                    // v0.54: a new pairing (another parent, the same one after a logout, a PIN remake) introduces Oiê again everywhere.
                    if (kind == "paired") { ls.contactsSynced = false; ls.linkedAt = state.clock(); state.forgetIntros() }
                    else if (ls.linkedAt == 0L) ls.linkedAt = state.clock()
                    pairing = false
                    if (kind == "paired" && catchUpWanted) {
                        catchUpWanted = false
                        val since = state.clock(); ls.catchingUpSince = since
                        main.postDelayed({ if (ls.catchingUpSince == since) ls.catchingUpSince = 0L }, app.oie.logic.CatchUp.GIVE_UP_MS)
                    }
                    ls.status = LinkState.Status.Connected; ls.downSince = 0L; loadContacts(); refreshPhotos()
                    // v0.61: when and as whom it was last up, for a later catch-up.
                    state.lastOnlineAt = state.clock()
                    bg { val own = runCatching { link?.ownChat() }.getOrNull().orEmpty(); if (own.isNotEmpty()) main.post { state.linkedAs = own } }
                    // v0.30: the link must know the line to the parent, so it may write to the parent's own chat if that's the line.
                    state.allowed.firstOrNull { it.parentLine }?.let { line -> bg { runCatching { link?.setParentLine(line.id) } } }
                    // L4: what failed while the link was down goes once more, and only once.
                    generateSequence { retryOnConnect.poll() }.toList().forEach { m -> bg { deliver(m, retried = true) } }
                }
                // v0.61: "replaced" (another connection of this same link took over) is a drop: the link is still good.
                "disconnected", "replaced" -> if (ls.status == LinkState.Status.Connected) { ls.status = LinkState.Status.Disconnected; ls.downSince = state.clock() }
                "loggedOut" -> { ls.status = LinkState.Status.LoggedOut; if (state.lastOnlineAt > 0) Diagnostics.log("link: last up ${(state.clock() - state.lastOnlineAt) / 3_600_000L} hours ago") }
                "history" -> if (state.realMode) o.optJSONArray("messages")?.let { catchUp(it) } ?: run { ls.catchingUpSince = 0L }
                "temporaryBan" -> { ls.status = LinkState.Status.Banned(((o.optLong("expiresInSeconds") + 3599) / 3600).toInt()); LinkService.stop(context) }
                "pairError" -> { pairing = false; ls.status = LinkState.Status.Off; ls.pairFailed = true }
                "message" -> if (state.realMode) receiveForKid(o)
                "contactsChanged" -> loadContacts()
                // v0.33: "Entregue" and "Vovó viu" under the kid's messages.
                "receipt" -> app.oie.logic.Receipts.of(o.optString("state"))?.let { r ->
                    val a = o.optJSONArray("ids") ?: return@let
                    state.heard((0 until a.length()).map { a.getString(it) }.toSet(), r)
                }
                "contactsSynced" -> { ls.contactsSynced = true; loadContacts() }
            }
        }
    }

    private companion object {
        /** A pause between two picture checks, so they never come in a burst (rule L3's spirit). */
        const val PICTURE_GAP_MS = 1_000L
        /** "Connecting" longer than this is stuck: whatsmeow's own 8 tries take a little over a minute. */
        const val STUCK_MS = 2L * 60 * 1000
    }
}
