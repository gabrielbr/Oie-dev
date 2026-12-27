# Flow: Kid receives messages

_Stage 5. Designed with `ux-user-flows` on 2026-11-18. Defaults marked **(proposed)** are Claude's, for the owner to confirm._

- **Actor and job story:** the kid with the tablet. *When someone in my family answers me or sends me something, I want to know and see or hear it easily, so I can feel close and answer back.*
- **Success measure:**
  - the kid opens a new message within the day it arrives;
  - replying from a notification takes 2 taps.
- **Entry points:**
  1. A notification on the tablet, which opens the conversation.
  2. The kid home, where an unread mark sits on the photo.
  3. The conversation already open, where the message appears live.
- **Preconditions:** the link is connected; the sender is an allowed contact.
- **Taps on the common path:** tap the notification, then press play on a voice message. That's 2 taps.

```mermaid
flowchart TD
  wa([A message arrives in the parent's WhatsApp]) --> allowed{From an allowed contact or group?}
  allowed -- No --> ignore([Not shown on the tablet at all.<br/>Stays only in the parent's WhatsApp])
  allowed -- Yes --> forKid{Meant for the kid? proposed rule}
  forKid -- No, an ordinary chat with the parent --> ignore
  forKid -- Yes --> quiet{Quiet hours and not an exception?}
  quiet -- Yes --> held[Kept quietly, no sound or notification] --> ends([At the end of the period: one notification<br/>'3 mensagens enquanto estava em silêncio'])
  quiet -- No --> notify[Notification: photo, name, 'Mandou um áudio']
  notify -- tap --> convo[Conversation, scrolled to the new message]
  convo -- voice --> play[Play, with the waveform and time]
  convo -- photo --> view[Full-screen photo, Voltar]
  convo -- reply --> send([Flow 'Kid sends a message'])
```

## Which messages reach the kid (the key rule)
_Approved by the owner on 2026-11-18, **to be tested with 3 families' real chats before the build**._
The parent's WhatsApp carries all of the parent's own chats. The kid must see only the family talking **to the kid**:
- **In a 1:1 chat with an allowed contact:** the tablet shows only messages sent **after the kid's last message** in that chat, for a window of 24 h. It also shows any message that **replies to** (quotes) one of the kid's messages, at any time. The parent's own chats with grandma before and between stay private.
- **In an allowed group:** the same rule, by default. The parent can switch a group to **"Mostrar tudo do grupo"** in the contact detail, for a family group made for the kid.
- **A family member starting a new conversation with the kid:** they start the message with the kid's name ("Tito, …") or reply to the kid's last message. Oiê shows a message that starts with the kid's name.

### v0.21: a greeting first, and all the kid's names
_The owner, 2026-11-19: accept a short greeting before the name, and let the kid have as many names as the family uses ("Francisco, but also Tito, Chico, Fran")._
- **Greetings:** one short greeting may come before the name: "Oi Tito", "Oi, Tito", "Olá Chico", "Bom dia, Fran", "Boa tarde Tito", "Boa noite Tito", "E aí Tito", "Ei Tito", "Oie Tito", "Oiê Tito", "Alô Tito"; in English "Hi", "Hey", "Hello", "Good morning". Capitals and accents don't matter.
- **Still private:** the name in the middle of a sentence ("Fala pro Tito que…", "Oi, o Tito está aí?" counts only if the name comes right after the greeting, so this one doesn't), and a longer name that only starts the same ("Titozão").
- **Names:** the kid's name plus any nicknames, set in Ajustes › Nomes ("Apelidos": "Tito, Chico, Fran"). Any of them counts. The kid's messages are still signed with the main name ("Francisco: …").

This rule needs testing. The trade-off is privacy for the parent's own chats against missing a message meant for the kid. It's the riskiest assumption in v1.

## Steps
| # | Screen | What the kid does | What the system does |
|---|---|---|---|
| 1 | **Notification** | Sees it on the tablet | Shows the sender's photo and name, plus what kind of message it is ("Mandou um áudio", "Mandou uma foto") or the first line of text. Oiê's own sound. One notification per contact, grouped. |
| 2 | **Conversation** | Taps the notification or the photo on the home | Opens scrolled to the first unread message, with a "Novas" line above it. |
| 3a | **Voice message** | Taps play | Plays it, with the waveform and time; tap again to pause. Speed 1× only **(proposed)**. |
| 3b | **Photo** | Taps it | Full screen, then **Voltar**. Saving to the tablet's gallery is off **(proposed: the parent's photos stay in WhatsApp)**. |
| 3c | **Sticker / text** | Reads | Shown inline. Stickers from the family's WhatsApp are shown as received. |
| 4 | **Reply** | Uses the composer | Flow "Kid sends a message". |

## v0.40: talk about the kid, and the parent taking over, stay private
_The owner, 2026-11-21: "Phrases like 'o Tito já chegou?' are being sent to the tablet and shouldn't. We must have a more efficient way to detect when the message is for him."_

**Why it happened:** "o Tito já chegou?" doesn't start with his name and isn't a reply, but it came within 24 hours of Tito's last message, so the window let it in. The window can't tell a message **to** Tito from one **about** him, or one to the parent.

**Two new signals inside the window** (the owner chose both; the window stays 24 h):
1. **Talks about the kid.** One of the kid's names right after a word like *o, a, do, da, no, na, ao, pro, pra, pelo, com, para, sobre, de, sem, até* (or *is, with, for, about, tell, ask* in English) is talk about him: "o Tito já chegou?", "como está a Lia?", "manda beijo pro Tito". It stays private. Speaking to him still counts: "Tito, …", "Oi Tito", "Te amo, Tito", "Beijo Tito", "Boa noite, Ana e Tito".
2. **The parent took over.** When the parent writes in that chat from their phone after the kid's last message, the window closes: what the family says next answers the parent. It reopens when the kid writes again. Only the time the parent wrote is kept on the tablet, never what they wrote.

**Unchanged:** a reply to one of the kid's messages, or a message that starts with his name (after at most one greeting), always reaches him. Groups set to "Mostrar tudo do grupo" and the line to the parent work as before.

**Already on the tablet:** a stored message that talks about the kid leaves the chat (the same rule is applied when the chat is shown).

| # | In WhatsApp (Vovó's chat) | Before | Now |
|---|---|---|---|
| 1 | Tito: "Oi vó" | — | — |
| 2 | Vovó: "Oi meu amor" | Tablet | Tablet (window) |
| 3 | Vovó: "o Tito já chegou?" | Tablet | Private (talks about him) |
| 4 | The parent: "Chegou sim" | Private | Private, and the window closes |
| 5 | Vovó: "Que bom, beijos" | Tablet | Private (after the parent) |
| 6 | Vovó: "Tito, te amo" | Tablet | Tablet (his name first) |
| 7 | Tito: "Te amo vó", then Vovó: "❤️ dorme bem" | Tablet | Tablet (the kid wrote again) |

**Known limits:**
- "Tito chegou?" (his name first, no comma) still reaches him: in chats, people address kids that way, and starting with the name is how the family talks to him.
- "Diga ao Tito que eu amo ele" stays private now; the parent passes it on.

## v0.11: playing voice
A voice message plays on tap and stops on a second tap. Only one plays at a time. It plays from a temporary copy of the sealed file, deleted when it ends.

## v0.27: moving pictures (animated stickers, videos, GIFs)
_The owner, 2026-11-19: "animated stickers are not being animated", and "make sure the chat supports video attachments and animated GIFs."_

| Arrives | In the chat | Tap |
|---|---|---|
| **Animated sticker** | Moves in a loop, like in WhatsApp (in the chat and in the sticker sheet) | — |
| **GIF** (WhatsApp sends them as short silent videos) | Plays in a loop, silent, in the bubble, with a small "GIF" label | Opens it big |
| **Video** | Its first frame, a ▶ and the length ("0:42") | Opens a full-screen player with sound: ▶/❚❚, the time, and Back to return |
| **Video over 64 MB** | "Vídeo grande: só abre no WhatsApp de Ana" (not downloaded to the tablet) | — |

- **"Remove animations" (Android setting) is on:** stickers and GIFs stay still on their first frame; a GIF plays when tapped. Videos only play when tapped, always.
- **Notifications:** "Mandou um vídeo", "Mandou um GIF".
- **Storage:** videos and GIFs are sealed on the tablet like photos.
- **The message rule doesn't change:** a video counts like any other message (reply, name in the caption, 24 h).

## v0.31: WhatsApp's own animated stickers
_The owner's test (2026-11-20): animated stickers from WhatsApp's own packs showed still._

- **Why:** WhatsApp's store packs aren't animated WebP files. They're **Lottie** animations ("application/was", a small zip with an animation file), which Android can't draw by itself. Animated WebP stickers from other packs already moved (v0.27).
- **Now:** Lottie stickers move with Airbnb's Lottie library (Apache 2.0, decision 0008), in the chat and in the sticker sheet. When the kid saves one and sends it back, it goes out as the same animated sticker.
- **"Remove animations" on:** they stay on their first frame, like the others.
- **The report** says which kind a sticker was (animated WebP, Lottie, still), with no picture.

## Branches
| At step | If | Then |
|---|---|---|
| — | From someone not allowed | Never shown, never notified (product law). It stays in the parent's WhatsApp. |
| — | Quiet hours, sender not an exception | Kept without sound. One summary notification when the period ends. |
| — | Quiet hours, sender is an exception | Normal notification. |
| 3a | Media still downloading | "Baixando…" with progress; tap to retry if it fails: "Não abriu. Toque para tentar de novo." |
| 3 | A message type Oiê can't show (a document, a location, a poll) | "{Vovó} mandou algo que só abre no WhatsApp." No link to WhatsApp (the tablet doesn't have it). |
| — | A message is deleted for everyone in WhatsApp | Removed on the tablet too, with "Mensagem apagada". |
| — | The link drops | The conversation still shows what's on the tablet. New messages stop, and the home shows "Peça para {nome} conectar de novo". |

## States per step
| Step | Empty | Loading | Error | Success | Offline |
|---|---|---|---|---|---|
| Conversation | "Mande o primeiro oi para {Vovó}." | Skeleton under 1 s | Media failed: retry | New messages under "Novas" | What's on the tablet; "Sem internet" |
| Voice | — | "Baixando…" | Retry | Plays | Plays if already downloaded |

## Exits
- Reply (flow "Kid sends a message").
- Back to the home; the unread mark clears.

## Remembers
- Read and unread per message.
- The playback position of a long voice message.

## Notes
- **Data:** received messages are stored on the tablet only, encrypted at rest **(proposed)**, and nowhere else: Oiê has no servers.
- **Notifications:** Oiê's own channel, so the parent can silence it in Android's settings too.
- **Product law** is tested here: an automated test sends from an un-allowed number and checks that nothing appears.

## Flow review (ux-user-flows §13)
| # | Question | Result |
|---|---|---|
| 1 | Job | ✅ |
| 2 | Entries | ✅ Notification, home, live. |
| 3 | Happy path | ✅ 2 taps to hear a voice message. |
| 4 | Branches | ✅ Not allowed, quiet hours, exceptions, unsupported, deleted, offline, unlinked. |
| 5 | States | ✅ |
| 6 | Errors | ✅ Retry on media; plain words. |
| 7 | Control | ✅ Back everywhere. |
| 8 | Progress and resume | ✅ "Novas" line; playback position kept. |
| 9 | Memory | ✅ |
| 10 | Exits | ✅ |
| 11 | Conventions | ✅ Grouped notifications; tap to play. |
| 12 | Speed | ✅ |
| 13 | Accessibility | ✅ Notifications are read aloud by TalkBack with the type in words; the play button has a 48dp target and a state label. |
| 14 | Ethics | ✅ No read receipts pushed onto the kid **(proposed: the kid's reads are not reported back)**; no streaks. |
| 15 | Evidence | 🔴 **The rule for which messages reach the kid is untested and is the riskiest decision in v1.** Prototype it with real family chats before building. |

**Issues**
- **Critical (for the build, not for this doc):** the "meant for the kid" rule. If it's wrong, either the kid sees the parent's private chats or misses family messages. Fix: test it with 3 families' real chat patterns before Stage 7, and decide with the owner.
- **Important:** a family member may not know to start with the kid's name. Fix: the kid's messages arrive tagged "Tito: …", so replies naturally follow; and add a one-line tip in the website's "for family" section.

## v0.34: the design pass
- The conversation now really opens on the first unread message, under a "Novas" line, as step 2 says (it opened on the oldest).
- A video still downloading says "Vídeo de 0:42, chegando…", with no ▶ (nothing to play yet).
- Pictures, video frames and profile photos are opened off the main thread, so the chat scrolls smoothly.
- A tap on a photo opens it big (v0.33); a family member's reaction shows under the message.

## v0.42: conversations that are the kid's own
Rule 4 ("Mostrar tudo do grupo") is now for people too, and the parent turns it on in the contact's editor: **"Conversa só de {kid}"**. Everything in such a chat reaches the kid: no name check, no 24-hour window, and none of v0.40's filters. The line to the parent is never treated this way (`MessageRule`, tested). See `contacts-quiet-hours.md`, v0.42.

## v0.46: groups as groups
Since v0.46 (decision 0016, flow `docs/flows/groups.md`), **everything in an allowed group reaches the kid**:
- every member, with their name on the message;
- people not on the kid's list, marked "Fora dos contatos";
- the parent's own messages in that group.

The rule above (name, reply, 24 hours, talk about the kid, the parent taking over) now applies to people (1:1 chats) only. A long press on any message, media included, opens Reagir.

## v0.52: Material 3 Expressive (decision 0018)
- **No step changes.**
- **Bubbles:** Material's large shape. One person's run joins up: the corners where their bubbles meet are small. The kid's on the secondary container, family's on the high surface container, no borders.
- **Groups:** the sender's name in primary; "Fora dos contatos" stays a word in an outlined tag.
- **"Novas":** a small Material chip in the middle, instead of a line.
- **The input:** a Material pill. The record button takes the medium FAB's look (primary container, rounded square, shadow) and turns round while recording.

**Review (§13):**
- **Memory ✅:** runs read as one person's.
- **Accessibility ✅:** the same labels and long-press actions.

## v0.56: a fix to the 24-hour window, and why something was held
_The owner, 2026-11-22: Tito wrote to his cousin in the morning; the cousin answered from their own phone at 17:00, not as a reply, and it never reached him. The tablet had linked again during the day._

- **Found:** the parent writing in a chat closes the window (v0.40). Oiê's own intro (v0.47) goes out a few seconds after the kid's message is timed. When it came back after a new link (or a restart), its id was no longer known, so it was taken for the parent, after the kid, and the window closed.
- **Fixed:** a message that starts with Oiê's mark ("Oiê ·") is never the parent writing (`RealInbox.parentWriting`, tested by `RealInboxTest` and `HeldReasonTest`, which failed before the fix).
- **Seen next time:** every message from an allowed chat that stays with the parent writes one line in the problem report, with the reason and never the text: `in: held (no_kid_message | after_24_hours | about_kid | parent_wrote | parent_line_note)` (`MessageRule.held`).
- **No change to the rule itself:** what reaches the kid is the same as before; only the false "parent wrote" is gone.


## v0.58: a line for each day
The owner: "lines separating days in chats, so my kid knows that one message was from another day."
- **Where:** in the conversation, above the first message of each day, and above the chat's first message.
- **What it looks like:** a hairline on each side, with the day in the middle in small muted text.
  - It isn't a chip, so it never competes with "Novas".
  - When a day starts where the unread messages start, the day line comes first and "Novas" sits under it.
- **What it says:**

  | Day | PT | EN |
  |---|---|---|
  | Today | Hoje | Today |
  | Yesterday | Ontem | Yesterday |
  | 2 to 6 days ago | the weekday ("Quarta") | "Wednesday" |
  | Older, this year | "18 de novembro" | "November 18" |
  | Older, another year | "18 de novembro de 2025" | "November 18, 2025" |

  The days follow the tablet's clock and time zone. A chat left open past midnight gets "Hoje" for the new day's messages; the earlier ones become "Ontem" the next time the chat opens.
- **Runs:** a day line cuts a run of joined bubbles, and in a group the sender's name shows again under it, as it does under "Novas".
- **TalkBack:** the line reads as its words ("Ontem") and is a heading, so a reader can jump from day to day.
- **Branches:**
  - a chat with no messages has no line;
  - reactions don't count, because they sit on a message;
  - the message the kid is sending (during its 5 seconds to undo) is today's.

## v0.58: pictures keep a shape the chat can hold (issue #88)
A GIF or video in a bubble takes its own shape, but only between 9:16 (an upright phone video) and 21:9. Outside that it's cropped to the nearest. An odd size used to close Oiê when the chat opened. Photos, stickers and video thumbnails were already a fixed size.

## v0.59: a message that arrives twice is kept once (issues #88, #90)
WhatsApp can deliver the same message again, for example after the tablet reconnects.
- **On arrival:** a message whose id is already in that chat is dropped. It's not notified, downloaded or marked read again. The problem report says "in: already have it, dropped".
- **On load:** copies saved twice before 0.59 are cleaned up, keeping the first.
- **In the chat:** each message id is listed once, whatever is stored.
- **Why:** the chat's list needs each message once. A repeated one closed Oiê on opening the chat (`Key … was already used`).

## v0.60: deleted messages say so, and WhatsApp's housekeeping never shows
The owner: "when users erase their message it shows that this type of message can only be seen in WhatsApp. We must inform that it was erased."
- **Deleted ("Apagar para todos"):** the message becomes "Mensagem apagada", in italics, in the chat, on the home and in a notification. This was already the rule for a plain deletion. What showed "só abre no WhatsApp" were the other shapes a deletion and its neighbours arrive in.
- **A deletion that arrives before its message** (out of order, after the tablet was offline): Oiê remembers it, and the message is dropped when it comes.
- **Wrappers WhatsApp now uses** are opened to the message inside, so they show as what they are:
  - a sticker with sound shows as its sticker (sound comes later, see "Stickers with sound");
  - a photo sent in an album shows as a photo.
- **Housekeeping that isn't a message** never shows: pins, "keep in chat", poll votes, encrypted reactions and comments, event replies, history notices, key shares. Before, each showed "só abre no WhatsApp".
- **Still "só abre no WhatsApp":** what really only opens there: a document, a location, a poll, a payment, a contact card outside the parent's own chat.
- **The problem report** names the kind of anything shown as "só abre no WhatsApp" (for example `in: only in WhatsApp (pollCreationMessageV3)`), never its content.

## v0.62: stickers with sound play
The owner, 2026-12-27: yes to playing the sound of WhatsApp's new stickers (step 2 of the plan in `docs/whatsapp-link.md`).
- **Job:** when Vovó sends a sticker with sound, the kid can hear it.
1. The sticker arrives and moves, silent, like any other.
2. Once its sound is on the tablet, a speaker and "Com som" show under it. Until then nothing hints at a sound that can't play yet.
3. The kid taps the sticker or the words: it plays three times, as on WhatsApp, and says "Parar som".
4. Another tap stops it. So does leaving the chat, or playing something else.

| Branch | What happens |
|---|---|
| The sound couldn't be brought | a plain sticker; the problem report says so |
| Quiet hours, for that person | "Som só depois do silêncio", and a tap does nothing |
| Long press | reactions, as on every message |
| "Remove animations" | the sticker is still; the sound works the same |
| Deleted for everyone | "Mensagem apagada"; the sound goes with it |
| The chat is opened again | always silent until tapped |

**Review (§13):** ✅ states, exits (tap again, leave), nothing plays by itself; the words and icon say it, never colour alone; the target is the whole sticker. 🟡 Evidence: not yet seen with a real sticker with sound from a family phone.
