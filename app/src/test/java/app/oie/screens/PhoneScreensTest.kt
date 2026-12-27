package app.oie.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.oie.data.AppState
import app.oie.ui.kid.Conversation
import app.oie.ui.kid.KidHome
import app.oie.ui.parent.ParentArea
import app.oie.ui.setup.Setup
import app.oie.ui.theme.OTokens
import app.oie.ui.theme.OieTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The rule "works at 360dp phone width" (AGENTS.md), and large text (Android's font size at 1.3×),
 * checked as screenshots (v0.13 audit). Phone portrait, mdpi so the files stay small.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-port-mdpi")
class PhoneScreensTest {
    @get:Rule val compose = createComposeRule()
    private val now = 1_795_020_000_000L

    @org.junit.Before fun pinTimeZone() { java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC")); app.oie.data.Background.dispatcher = kotlinx.coroutines.Dispatchers.Unconfined }

    private fun ready(): AppState = AppState(clock = { now }).apply {
        parentName = "Ana"; kidName = "Tito"
        link.pretendLinked()
        allowed.addAll(link.contacts().take(5))
        setPin("402817")
        finishSetup()
        kidNoticeSeen = true
    }

    private fun shot(name: String, bigText: Boolean = false, content: @Composable () -> Unit) {
        if (bigText) org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        compose.setContent {
            OieTheme(dark = false) {
                val c = OieTheme.colors
                androidx.compose.runtime.CompositionLocalProvider(app.oie.ui.text.LocalStrings provides app.oie.ui.text.Pt) {
                    Box(Modifier.fillMaxSize().background(c.page).border(OTokens.Size.frame, c.frameLine).padding(OTokens.Size.frame)) { content() }
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/phone/$name.png")
    }

    @Test fun kidHome() = shot("p01-kid-home") { KidHome(ready()) }
    @Test fun kidHomeBigText() = shot("p02-kid-home-big-text", bigText = true) { KidHome(ready()) }
    @Test fun conversation() = shot("p03-conversation") { Conversation(ready(), "vovo") }
    @Test fun conversationBigText() = shot("p04-conversation-big-text", bigText = true) { Conversation(ready(), "vovo") }
    @Test fun parentContacts() = shot("p05-parent-contacts") { ParentArea(ready().apply { realMode = true }, 0) }
    @Test fun parentQuiet() = shot("p06-parent-quiet") { ParentArea(ready(), 1) }
    // v0.44: Ajustes and Ajuda are separate sections.
    @Test fun parentSettings() = shot("p07-parent-settings") { ParentArea(ready().apply { realMode = true; linkState.on = true; linkState.status = app.oie.data.LinkState.Status.Connected }, 2) }
    @Test fun parentHelp() = shot("p56-parent-help", bigText = true) { ParentArea(ready(), 3) }
    // v0.46: the group chat with names and "Fora dos contatos", at 1.3× text.
    @Test fun groupChat() = shot("p58-group-chat", bigText = true) {
        app.oie.ui.kid.Conversation(ready().apply {
            kidNoticeSeen = true; reactTipUsed = true
            messages += app.oie.logic.Message("g1", "primos", false, now - 50 * 60_000, app.oie.logic.Kind.TEXT, "Domingo tem bolo aqui em casa", sender = "5511987650001@s.whatsapp.net")
            messages += app.oie.logic.Message("g3", "primos", false, now - 40 * 60_000, app.oie.logic.Kind.TEXT, "Eu levo a bola", sender = "88776655@lid", senderAlt = "5511912345678@s.whatsapp.net", senderName = "Lucas Andrade Ferreira")
            messages += app.oie.logic.Message("g4", "primos", true, now - 30 * 60_000, app.oie.logic.Kind.TEXT, "Eu vou")
        }, "primos")
    }
    // v0.58: a line for each day, on a phone at 1.3× text; the oldest is a date from another year.
    @Test fun conversationDays() = shot("p62-conversation-days", bigText = true) {
        val day = 24L * 60 * 60_000
        app.oie.ui.kid.Conversation(ready().apply {
            kidNoticeSeen = true; reactTipUsed = true
            messages += app.oie.logic.Message("d1", "vovo", false, now - 400 * day, app.oie.logic.Kind.TEXT, "Feliz aniversário, Tito")
            messages += app.oie.logic.Message("d2", "vovo", true, now - 400 * day + 60_000, app.oie.logic.Kind.TEXT, "Obrigado, vó")
            messages += app.oie.logic.Message("d3", "vovo", false, now - 2 * day, app.oie.logic.Kind.TEXT, "Tito, domingo tem bolo")
            messages += app.oie.logic.Message("d4", "vovo", true, now - 60_000, app.oie.logic.Kind.TEXT, "Eu vou")
            lastSeen["vovo"] = now
        }, "vovo")
    }
    // v0.62: a sticker with sound on a phone at 1.3× text (the picture itself is missing here; its place is kept).
    @Test fun stickerWithSound() = shot("p64-sticker-with-sound", bigText = true) {
        Conversation(ready().apply {
            reactTipUsed = true
            messages += app.oie.logic.Message("ss", "vovo", false, now - 10 * 60_000, app.oie.logic.Kind.STICKER, replyTo = "k1", media = "missing.sealed", sound = "sound.sealed")
            lastSeen["vovo"] = now
        }, "vovo")
    }
    // v0.61: "Deixar sempre ligado" on a phone at 1.3× text.
    @Test fun connectionKeepOn() = shot("p63-connection-keep-on", bigText = true) {
        ParentArea(ready().apply { realMode = true; linkState.on = true; linkState.status = app.oie.data.LinkState.Status.Connected; batteryLimits = true }, 2)
    }
    // v0.50: Novas on a phone, with a group in it, at 1.3× text.
    @Test fun kidHomeUnread() = shot("p61-kid-home-unread", bigText = true) { KidHome(ready().apply { kidNoticeSeen = true; messages += app.oie.logic.Message("pg", "primos", false, now - 60_000, app.oie.logic.Kind.TEXT, "Quem vem domingo?", sender = "5511987650001@s.whatsapp.net") }) }
    // v0.48: Fotos and Mosaico on a phone, with the sections, at 1.3× text.
    @Test fun kidHomePhotos() = shot("p59-kid-home-photos", bigText = true) { KidHome(ready().apply { kidNoticeSeen = true; homeView = "photos" }) }
    @Test fun kidHomeMosaic() = shot("p60-kid-home-mosaic", bigText = true) { KidHome(ready().apply { kidNoticeSeen = true; homeView = "mosaic" }) }
    // v0.45: news first, highlighted, at 1.3× text.
    @Test fun kidHomeNews() = shot("p57-kid-home-news", bigText = true) { KidHome(ready().apply { kidNoticeSeen = true; messages += app.oie.logic.Message("t1", allowed[3].id, false, now - 5 * 60 * 1000, app.oie.logic.Kind.TEXT, "Tito, vamos ao parque sábado?") }) }
    @Test fun setupRisk() = shot("p08-setup-risk") { Setup(AppState(), 1, onClose = {}) }
    @Test fun setupNames() = shot("p09-setup-names", bigText = true) { Setup(AppState().apply { parentName = "Ana"; kidName = "Tito" }, 3, onClose = {}) }
    @Test fun stickers() = shot("p10-stickers") { Conversation(ready(), "vovo", openStickers = true) }
    @Test fun setupContactsSyncing() = shot("p13-setup-contacts-syncing", bigText = true) {
        Setup(ready().apply {
            realMode = true
            real = object : app.oie.data.WhatsAppLink {
                override val connected = true
                override val profileName: String? = null
                override fun contacts() = listOf(app.oie.logic.Contact("g1@g.us", "Família", isGroup = true))
                override fun send(message: app.oie.logic.Message) {}
            }
            allowed.clear(); linkState.status = app.oie.data.LinkState.Status.Connected; linkState.linkedAt = now - 5_000
        }, 5, onClose = {})
    }
    @Test fun problemsAfterACrash() {
        app.oie.data.Diagnostics.init(java.nio.file.Files.createTempDirectory("diag").toFile(), "Oiê test")
        app.oie.data.Diagnostics.log("send PHOTO: failed: test"); app.oie.data.Diagnostics.recordCrash(now)
        shot("p11-problems-crash", bigText = true) { ParentArea(ready(), 3) }
        app.oie.data.Diagnostics.clear()
    }
    @Test fun connectionAfterACrash() {
        app.oie.data.Diagnostics.init(java.nio.file.Files.createTempDirectory("diag").toFile(), "Oiê test")
        app.oie.data.Diagnostics.recordCrash(now)
        shot("p12-connection-crash") { ParentArea(ready().apply { realMode = true; link.pretendDropped() }, 2) }
        app.oie.data.Diagnostics.clear()
    }

    // v0.19: a name for the kid, and the number for the parent, at 360dp and 1.3× text.
    private fun renamed() = ready().apply { realMode = true; allowed[0] = allowed[0].copy(waName = "Maria Silva") }
    @Test fun contactsRenamed() = shot("p14-contacts-renamed", bigText = true) { ParentArea(renamed(), 0) }
    @Test fun contactEditor() = shot("p15-contact-editor", bigText = true) {
        val s = renamed()
        Column(Modifier.padding(OTokens.Spacing.space4)) { app.oie.ui.parent.ContactEditor(s.allowed[0], "Tito", s.link.contacts(), {}, {}, onRemove = {}) }
    }
    @Test fun setupContactsPicked() = shot("p16-setup-contacts-picked", bigText = true) { Setup(renamed().apply { realMode = false }, 5, onClose = {}) }

    // v0.21: nicknames in Ajustes e ajuda, and a paused chat, at 1.3× text.
    @Test fun settingsNicknames() = shot("p17-settings-nicknames", bigText = true) { ParentArea(ready().apply { kidNicknames += listOf("Titinho", "Ti") }, 2, names = true) }
    @Test fun contactsPaused() = shot("p18-contacts-paused", bigText = true) { ParentArea(ready().apply { realMode = true; allowed[1] = allowed[1].copy(paused = true) }, 0) }

    // v0.22: the emoji field and the preview at 1.3× text, scrolled to them.
    @Test fun settingsSignature() = shot("p19-settings-signature", bigText = true) {
        androidx.compose.foundation.layout.Column(Modifier.padding(OTokens.Spacing.space4)) {
            app.oie.ui.setup.Field("Emoji antes do nome", "😎", {}, "Opcional. Escolha um no teclado.")
        }
    }

    // v0.25: the kid's home as it opens inside the bubble's phone-sized window, at 1.3× text.
    @Test fun settingsBubble() = shot("p21-settings-bubble", bigText = true) {
        Column(Modifier.padding(OTokens.Spacing.space4)) { app.oie.ui.parent.BubbleSetting(ready().apply { bubbleOn = true }) }
    }
    // v0.42: Arrumar and the favorites on a phone, at 1.3× text.
    @Test fun kidHomeArrange() = shot("p54-kid-home-arrange", bigText = true) {
        Column(Modifier.padding(OTokens.Spacing.space4)) { app.oie.ui.kid.Arrange(ready().apply { toggleFavorite(allowed[2].id) }) }
    }
    @Test fun kidHomeFavorites() = shot("p55-kid-home-favorites", bigText = true) { KidHome(ready().apply { toggleFavorite(allowed[2].id) }) }

    // v0.41: the unread mark switch on a phone, at 1.3× text.
    @Test fun settingsUnreadMark() = shot("p53-settings-unread-mark", bigText = true) {
        Column(Modifier.padding(OTokens.Spacing.space4)) { app.oie.ui.parent.UnreadMarkSetting(ready().apply { allowed.add(0, app.oie.logic.Contact("1203630@g.us", "Ana", isGroup = true, parentLine = true)) }) }
    }
    @Test fun kidHomeInTheBubble() = shot("p20-kid-home-bubble", bigText = true) { KidHome(ready()) }

    // v0.27: videos and a GIF in the chat on a phone, at 1.3× text.
    @Test fun conversationVideos() = shot("p22-conversation-videos", bigText = true) {
        Conversation(ready().apply {
            messages += app.oie.logic.Message("v1", "vovo", false, now - 15 * 60 * 1000, app.oie.logic.Kind.VIDEO, "Tito, olha o gato", durationSec = 42)
            messages += app.oie.logic.Message("v2", "vovo", false, now - 12 * 60 * 1000, app.oie.logic.Kind.VIDEO, durationSec = 300, size = 90L * 1024 * 1024)
            messages += app.oie.logic.Message("g1", "vovo", false, now - 10 * 60 * 1000, app.oie.logic.Kind.GIF, durationSec = 3)
        }, "vovo")
    }

    // v0.28: the photo-or-video sheet and a video's preview on a phone, at 1.3× text.
    @Test fun attachSheet() = shot("p23-attach-sheet", bigText = true) { app.oie.ui.kid.AttachSheet(ready(), "camera", {}, {}, {}, {}, {}) }
    @Test fun videoTooLong() = shot("p24-video-too-long", bigText = true) {
        app.oie.ui.kid.VideoPreview(app.oie.ui.kid.VideoDraft(android.net.Uri.parse("content://test/clip"), gif = false, problem = app.oie.data.VideoPrep.Why.TOO_LONG), "Vovó", {}, {}, {})
    }

    // v0.29: a chat's bubble window: only that chat, the field focused (the keyboard comes up on a device).
    @Test fun chatBubble() = shot("p25-chat-bubble", bigText = true) { Conversation(ready(), "vovo", inBubble = true, onLeave = {}) }
    @Test fun chatBubbleTyping() = shot("p26-chat-bubble-typing", bigText = true) {
        Conversation(ready().apply { drafts["vovo"] = "Oi vó, tudo bem? Domingo eu vou" }, "vovo", inBubble = true, onLeave = {})
    }

    // v0.33: the family features on a phone at 1.3x text.
    private fun family() = ready().apply {
        nudgeOn = true
        allowed[0] = allowed[0].copy(birthday = "11-18"); allowed[1] = allowed[1].copy(needYou = true)
        messages += app.oie.logic.Message("t1", "vovo2", true, now - 9L * 24 * 60 * 60 * 1000, app.oie.logic.Kind.TEXT, "Oi vô")
        val i = messages.indexOfFirst { it.id == "s3" }
        messages[i] = messages[i].copy(reactions = mapOf("kid" to "❤️", "x" to "❤️"))
        messages += app.oie.logic.Message("k9", "vovo", true, now - 5 * 60 * 1000, app.oie.logic.Kind.TEXT, "Também tô com saudade", receipt = app.oie.logic.Receipt.DELIVERED)
    }
    @Test fun kidHomeFamily() = shot("p27-kid-home-family", bigText = true) { KidHome(family()) }
    @Test fun conversationFamily() = shot("p28-conversation-family", bigText = true) { Conversation(family(), "vovo") }
    @Test fun drawPad() = shot("p29-draw-pad", bigText = true) { app.oie.ui.kid.DrawPad("Vovó", {}, {}) }
    @Test fun reactionSheet() = shot("p30-reaction-sheet", bigText = true) { val s = family(); app.oie.ui.kid.ReactionSheet(s.messages.first { it.id == "s3" }, {}, {}, {}) }
    @Test fun contactEditorFamily() = shot("p31-contact-editor-family", bigText = true) {
        val s = family()
        androidx.compose.foundation.layout.Column(Modifier.padding(OTokens.Spacing.space4)) { app.oie.ui.parent.ContactEditor(s.allowed[1].copy(birthday = "31/02"), "Tito", s.link.contacts(), {}, {}, onRemove = {}) }
    }
    @Test fun listenBeforeSending() = shot("p32-listen-before-sending", bigText = true) {
        Conversation(family(), "vovo", pendingPreview = app.oie.logic.Message("kv", "vovo", true, now, app.oie.logic.Kind.VOICE, durationSec = 8, media = "missing.sealed"))
    }
    @Test fun photosGrid() = shot("p33-photos", bigText = true) { val s = family(); app.oie.ui.kid.PhotosScreen(s, s.allowed[0], {}, {}) }

    @Test fun setupWelcome() = shot("p34-setup-welcome", bigText = true) { app.oie.ui.setup.Setup(AppState(), 0, onClose = {}) }
    @Test fun setupQuiet() = shot("p35-setup-quiet", bigText = true) { app.oie.ui.setup.Setup(ready(), 6, onClose = {}) }
    @Test fun setupDone() = shot("p36-setup-done", bigText = true) { app.oie.ui.setup.Setup(ready(), 7, onClose = {}) }
    @Test fun periodEditor() = shot("p37-period-editor", bigText = true) { val s = ready(); androidx.compose.foundation.layout.Column(Modifier.padding(OTokens.Spacing.space4)) { app.oie.ui.parent.PeriodEditor(s.periods[0], {}, {}, {}) } }
    @Test fun parentPin() = shot("p38-parent-pin", bigText = true) { app.oie.ui.parent.ParentPin(ready()) }
    @Test fun pairQr() = shot("p39-pair", bigText = true) { app.oie.ui.parent.PairScreen(ready().apply { linkState.on = true; linkState.status = app.oie.data.LinkState.Status.Qr("2@sample-code-for-the-screenshot,abc,def,ghi") }) }
    @Test fun videoScreen() = shot("p40-video-screen", bigText = true) { app.oie.ui.kid.VideoScreen(null, gif = false, from = "Vovó", onBack = {}) }
    @Test fun needYouAsk() = shot("p41-need-you-ask", bigText = true) { androidx.compose.foundation.layout.Box(Modifier.padding(OTokens.Spacing.space4)) { app.oie.ui.kid.NeedYouCard("Mãe e Vovô", {}, {}) } }
    @Test fun forgotPin() = shot("p42-forgot-pin", bigText = true) { app.oie.ui.parent.ForgotPin(ready().apply { realMode = true }, 0) }
    @Test fun linkQr() = shot("p43-link-qr", bigText = true) { app.oie.ui.setup.Setup(AppState(clock = { now }).apply { linkState.on = true; linkState.status = app.oie.data.LinkState.Status.Qr("2@sample-code-for-the-screenshot,abc,def,ghi") }, 2, onClose = {}) }
    @Test fun setupPin() = shot("p44-setup-pin", bigText = true) { app.oie.ui.setup.Setup(AppState(), 4, onClose = {}) }
    @Test fun recording() = shot("p45-recording", bigText = true) { Conversation(family(), "vovo", recordingPreviewSec = 115) }

    // v0.36: family statuses on a phone at 1.3x text.
    private fun statuses() = ready().apply {
        statusesOn = true; linkedSince = now - 20L * 60 * 60 * 1000
        statuses += app.oie.logic.Status("st1", "vovo", "vovo", now - 2L * 60 * 60 * 1000, app.oie.logic.Kind.TEXT, "Bolo de laranja saindo do forno")
        statuses += app.oie.logic.Status("st3", "bia", "bia", now - 5L * 60 * 60 * 1000, app.oie.logic.Kind.TEXT, "Praia hoje", viewed = true)
    }
    @Test fun kidHomeStatuses() = shot("p44-kid-home-statuses", bigText = true) { KidHome(statuses()) }
    @Test fun statusViewer() { compose.mainClock.autoAdvance = false; shot("p45-status-viewer", bigText = true) { app.oie.ui.kid.StatusViewer(statuses(), "vovo", {}) } }
    @Test fun statusReply() { compose.mainClock.autoAdvance = false; shot("p46-status-reply", bigText = true) { app.oie.ui.kid.StatusViewer(statuses(), "vovo", {}, startReplying = true) } }
    @Test fun settingsStatuses() = shot("p47-settings-statuses", bigText = true) { androidx.compose.foundation.layout.Column(Modifier.padding(OTokens.Spacing.space4)) { app.oie.ui.parent.StatusSetting(statuses()) } }

    // v0.37: posting on a phone at 1.3x text.
    private fun posting() = statuses().apply {
        postingOn = true
        statuses += app.oie.logic.Status("me1", app.oie.logic.Statuses.MINE, "", now - 30L * 60 * 1000, app.oie.logic.Kind.TEXT, "Fiz um desenho do Bento",
            viewed = true, audience = listOf("vovo", "mae", "vovo2", "bia"))
    }
    @Test fun kidHomePosting() = shot("p48-kid-home-posting", bigText = true) { KidHome(posting()) }
    @Test fun postSheet() = shot("p49-post-sheet", bigText = true) { val s = posting(); app.oie.ui.kid.PostSheet(s, false, {}, {}) }
    @Test fun statusWriter() = shot("p50-status-writer", bigText = true) { app.oie.ui.kid.StatusWriter(posting(), {}, {}, start = "Fiz um desenho do Bento") }
    @Test fun ownStatus() { compose.mainClock.autoAdvance = false; shot("p51-own-status", bigText = true) { app.oie.ui.kid.StatusViewer(posting(), app.oie.logic.Statuses.MINE, {}) } }
    @Test fun settingsPosting() = shot("p52-settings-posting", bigText = true) { androidx.compose.foundation.layout.Column(Modifier.padding(OTokens.Spacing.space4)) { app.oie.ui.parent.StatusSetting(posting()) } }
    /** v0.38: every kind of preview on the home: unread text, a photo with its words, a sticker, a voice message that didn't go, a long old text. */
    private fun previews() = ready().apply {
        kidNoticeSeen = true
        val day = 24L * 60 * 60 * 1000
        messages.removeAll { true }
        messages += app.oie.logic.Message("v1", "vovo", false, now - 5 * 60_000, app.oie.logic.Kind.TEXT, "Tito, olha o bolo que eu fiz hoje para o domingo")
        messages += app.oie.logic.Message("m1", "mae", true, now - day, app.oie.logic.Kind.PHOTO, "Olha meu desenho")
        messages += app.oie.logic.Message("z1", "vovo2", true, now - 3 * day, app.oie.logic.Kind.STICKER, "Te amo")
        messages += app.oie.logic.Message("b1", "bia", true, now - 60 * 60_000, app.oie.logic.Kind.VOICE, durationSec = 72)
        failed += "b1"
        messages += app.oie.logic.Message("p1", "primos", true, now - 10 * day, app.oie.logic.Kind.TEXT, "Quem vai\nno sábado?")
    }
    @Test fun homePreviews() = shot("p49-kid-home-previews") { KidHome(previews()) }
    @Test fun homePreviewsBig() = shot("p50-kid-home-previews-big-text", bigText = true) { KidHome(previews()) }
}
