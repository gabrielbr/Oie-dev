# The WhatsApp link

How Oiê connects the kid's tablet to the parent's WhatsApp (decision 0001: a linked device on the
tablet; decision 0003: built on whatsmeow). **Status:** 🟡 in use on the owner's tablet. Since v0.12
there is no sample and no rule test in the app: the link is the kid's side. (Before that, v0.5–v0.11
had a read-only rule test, and v0.8 turned the kid's side to the real link once the parent turned it on
(`AppState.realMode`, off by default). The kid's side then talks through `RealLink` as its
`WhatsAppLink`. `SampleLink` stays only as test data for the screenshot tests.)

### Problems and crashes (v0.14)
- Every exported `Link` method recovers a panic into an error (`guard`). Panics and the library's warnings and errors reach the app as `log` events, and go into the problem report (`Diagnostics`, `docs/flows/problem-report.md`).
- After a `LoggedOut`, the app drops the spent `Link`, and the next start opens a fresh one, with a new device and a new QR.
- Photos carry width, height and a 72px JPEG preview.
- gomobile can't bind exported functions with more than two results, so helpers like `jpegInfo` stay unexported. `build-aar.sh` fails loudly if one slips in.

### The first real crash, found and fixed (v0.16)
- **What the owner's report showed:** `paired`, then one second later a `JSONException`, because `Contacts()` returned `"null"`. Right after linking there are no contacts and no groups yet, and Go encodes a nil slice as `null`.
- **The consequence:** the crash killed the app mid-link, and WhatsApp removed the half-linked device.
- **A second crash:** the sticky `LinkService` was restarted by Android from the background, and `startForeground` then threw `ForegroundServiceStartNotAllowedException`, over and over.
- **The fixes:**
  - `encodeContacts` always gives a list (tested);
  - `ContactsJson.parse` treats anything else as empty (tested);
  - every background task in `RealLink` runs through `bg {}`, which reports an error instead of crashing;
  - the service stops quietly when Android refuses, and starts again when Oiê opens.

### Exits the app can't catch (v0.15)
`Open` points Go's crash output (`debug.SetCrashOutput`) at `whatsapp-link.db.crash`, next to the session. A fatal error ends the whole process with no Android crash, so on the next start the app moves that file into the problem report. It also reads `ActivityManager.getHistoricalProcessExitReasons` (Android 11+) for exits not reported yet.

### "Contacts complete" (v0.17)
The link emits `contactsSynced` when WhatsApp's contact snapshot has been applied (`AppStateSyncComplete` for `critical_unblock_low`), or after its own one-time fetch. The app's `ContactSync.state` turns that, the count of people and the time since linking into the status line.

### Profile pictures (v0.26)
`Picture(chat, knownID)` asks WhatsApp for an allowed contact's picture (preview size), passing the id the app has, so an unchanged picture isn't downloaded. It's called for allowed contacts only, at most once a day each and one per second, on its own thread. "Not set" and "hidden from you" both read as no picture.

### Temporary files (v0.23)
The session database opens with `temp_store(2)`: SQLite keeps its temporary tables in memory. Android has none of the temp folders SQLite looks for, so large writes failed with "disk I/O error (6410)" (`SQLITE_IOERR_GETTEMPPATH`); the owner's report (issue #34) showed it when WhatsApp sent the redacted phone numbers of joined groups.

### Numbers (v0.19)
Each person in `Contacts()` carries `phone`: the digits of a phone-number id, or, for a contact WhatsApp knows only by a private id (LID), the number from the store's LID-to-phone map when it has one; empty otherwise. Groups have none. It's for the parent to check they picked the right person; the kid never sees it. Names the parent gives the kid stay on the tablet; nothing is written to WhatsApp (decision 0004).

### Contacts (v0.12)
The phone sends the parent's contacts a few seconds after linking. The link emits `contactsChanged` once per burst (on `AppStateSyncComplete`, `Contact` and `PushName`) and the app reloads `Contacts()`. If none have come 8 s after connecting, it asks once for the contact list (`FetchAppState(critical_unblock_low)`, only if not synced). `LookUp(phone)` checks a typed number with `IsOnWhatsApp`, for "Adicionar pelo número".

### v0.8 on the kid's side
- **Receiving:** `RealInbox.toMessage` comes first. It drops chats that aren't allowed, the parent's own messages, and the tablet's own sends echoing back (all tested). Then comes `Inbox.decide`, then the notification. Photos, stickers and voice that are kept are downloaded and sealed.
- **Sending:** text, photos, and stickers (as JPEG pictures) go through `SendPace`. Each send uses the message's own id. A send that fails while the link is down is retried once, on the next "connected" (L4); after that it's marked failed for the kid. Voice goes as a WhatsApp voice note (PTT) since v0.11, Opus in Ogg on Android 10+, AAC before. Since v0.39, a voice note or a real sticker (no caption in WhatsApp) is preceded by the kid's name on its own line, once per burst of 2 minutes per chat (`NameLine`, tested). It's a normal paced send with an id of ours, and if it fails the message isn't sent.

## How it fits together
```
WhatsApp servers ⇄ whatsmeow (Go, link/) ⇄ gomobile AAR ⇄ WhatsmeowLink (Kotlin, : WhatsAppLink) ⇄ Inbox.decide ⇄ the app
```
- **`link/`:** a Go module that wraps whatsmeow. `link/build-aar.sh` builds `oielink.aar` with
  gomobile for arm64 and armv7. It's about 7 MB per architecture inside the APK.
- **Events go up as `(kind, json)`** to a Kotlin listener. Every message goes through
  `Inbox.decide` **before** anything is stored, so the product law holds at a single point.
- **The session** (keys and protocol state) is a SQLite file in the app's private storage.

## The rules (L1–L9)
WhatsApp can restrict or ban a number that uses an unofficial client, and nothing removes that
risk (decision 0001). These rules keep Oiê looking like what it is, one family typing, and stop a
bug from looking like a bot. They follow what wacli (wacli.sh, also built on whatsmeow) does.

| # | Rule | How |
|---|---|---|
| L1 | **Honest device name.** The parent sees "Oiê" in WhatsApp's Linked devices. | `store.SetOSInfo("Oiê", …)` |
| L2 | **Only allowed chats.** Sends go only to contacts the parent allowed, never to the parent's own number, never to a list. | `Inbox.decide`, the allowed list; no bulk send anywhere |
| L2 (v0.21) | **The parent's own chat gets only Oiê's answers to the parent's commands** ("/Tito parar"), never anything from the kid (decision 0005). | `SendSelfNote`; `ParentCommand` reads commands only from the parent's own account |
| L2 (v0.30) | **The parent's own chat may receive the kid's messages only when the parent made it the line to the kid** (WhatsApp refused the one-person group; decision 0007). | `SetParentLine`, `target` |
| L2 (v0.36) | **Statuses never go to the status broadcast.** A reaction or a reply to a family status goes to the poster's own chat (the broadcast would reach the parent's whole status audience). Only statuses from allowed, unpaused people are kept; never the parent's own, never other broadcast lists. | `ToIncoming`, `SendStatusReaction`, `SendStatusReply` (via `target`) |
| L2 (v0.37) | **A kid's status goes only to the people in Contatos** (allowed, unpaused, people; not groups, not the parent line). The patched whatsmeow sends a status to a chosen list instead of the parent's status audience; the list is set and cleared around each post, and an empty list is refused, so it can never fall back. At most 64 people. | `StatusAudience`, `sendStatus`, `_whatsmeow-patch/broadcast.go` |
| L3 | **Human pace.** At least 4 s between sends, at most 20 in 10 minutes (v0.41, the owner's low-risk pass; was 2 s and 30). The app waits rather than refuses. | `SendPace` (tested) |
| L4 | **No duplicates.** A send is retried at most once, with the same message ID, only after a reconnect. Other errors show "Não foi" with Tentar de novo for the kid. | whatsmeow `SendRequestExtra{ID}` |
| L5 | **Bounded reconnects.** whatsmeow reconnects on its own, waiting 2 s longer each time, and stops after 8 tries. Then the app tries when the network comes back, the screen turns on or Oiê opens, and by itself after 1, 2, 5, 10, 15 and then every 30 minutes (v0.61). Never a new QR by itself. | `AutoReconnectHook`; `LinkService`, `LinkRetry` (tested), `KeepLinkJob` |
| L6 | **Little history.** At a first pairing, ask for 1 day of history and show nothing from before the link. The one exception (v0.61, decision 0022): when the **same** WhatsApp is linked again, take what came to the kid's chats since the tablet was last connected, 60 days at most. Nothing else in the history is kept. | `HistorySyncConfig` limits; `catchup.go`, `CatchUp` (tested) |
| L7 | **No fake activity.** No automatic "online", "typing" or read receipts. Presence is sent only so WhatsApp knows the name. | no `SendChatPresence`, no `MarkRead` (open question: read receipts) |
| L7 (v0.36) | **One exception: a family status the kid watched is marked viewed,** only when the parent turned Novidades on (the owner chose it, 2026-11-20; the switch says views show as the parent). Chats still send no read receipts. | `MarkStatusViewed` |
| L7 (v0.55) | **Second exception: a message that reached the kid is marked read** on the parent's WhatsApp as it arrives, so the parent isn't notified of what isn't theirs (decision 0019; on by default, switch in Ajustes, the switch says the sender sees the ticks). Never what stays with the parent, never the parent's line or own chat, never a broadcast. | `ReadMark`, `MarkChatRead`, `readTarget` (tested) |
| L8 | **The session stays on the tablet,** in the app's private no-backup storage, and is deleted when the parent unlinks. | `noBackupFilesDir`; `Unlink` deletes it |
| L9 | **A ban stops everything.** On `TemporaryBan` or `LoggedOut`, stop sending. Tell the parent in plain words, in the parent area. Never retry around it. | `events.TemporaryBan`, `events.LoggedOut` |

## Mapping whatsmeow to Oiê
| whatsmeow | Oiê |
|---|---|
| `GetQRChannel` + `Connect` | Setup step "Conectar": the QR the parent scans in WhatsApp › Linked devices |
| `PairPhone` | The "Usar código" option, if the QR is hard to scan |
| `events.Message` (text, image, audio PTT, sticker) | `Inbox.decide`, then shown or dropped |
| `ProtocolMessage` type `REVOKE` | "Mensagem apagada" |
| Quoted message (`ContextInfo.StanzaID`) | the message rule's "reply to the kid" |
| `SendMessage`, `Upload` (image, audio) | `SendTextWithID`, `SendImage`, `SendVoice` (PTT): the kid's sends, through `SendPace`, one id per message (L4) |
| Own chat (`IsSelfChat`, by number or LID) | Only stickers are taken from it, offered to the kid (v0.10, `docs/flows/family-stickers.md`) |
| `SendSticker` | A family sticker the kid saved, as a real WebP sticker (v0.10) |
| `Download` | `Link.Download(id)`: a received photo, voice note or sticker, as bytes the app seals at once (`Photos.keepBytes`). The last 200 received stay downloadable. |
| `events.Connected` / `Disconnected` / `LoggedOut` / `StreamReplaced` | Conexão state; "Peça para {nome} conectar de novo" |
| `events.TemporaryBan` (codes 101–106) | rule L9 |

## In the background (v0.7)
The link belongs to the app process (`OieApp`), not to a screen. While it should listen (today: the
link is on), `LinkService` keeps it alive as a foreground service of type `remoteMessaging`,
with a silent, minimum-priority notification ("O Oiê está conectado.") on its own channel. It
reconnects when the network comes back, stops on a ban, and stops when the test is deleted.
Android may still pause the network in deep sleep (Doze); messages then arrive when the tablet wakes.

**v0.20:** `start()` runs on every return to the screen. It now asks `IsConnected()` first (`LinkStart.decide`) and leaves an up connection alone; `Connect()` treats whatsmeow's `ErrAlreadyConnected` as success and emits `connected`. Before, that error showed "disconnected" over a working link. `KeepAliveTimeout` and `KeepAliveRestored` go into the problem report; whatsmeow itself reconnects after 3 minutes of missed keep-alives.

## Size
The library adds about 9 MB per architecture. Since v0.6 each release has one APK per architecture
(about 21 MB) plus the universal one (about 40 MB) for manual installs and for copies older than
v0.6. Self-update picks the tablet's own (`UpdateRules.offer`).

## Licence
whatsmeow is **MPL-2.0**: its own files stay MPL-2.0, and Oiê's code can stay closed. When Oiê
ships with it, we must:
- say in Ajuda › Sobre that it includes whatsmeow under MPL-2.0;
- link to its source, github.com/tulir/whatsmeow, at the exact commit (`link/go.mod`).

**Since v0.37 Oiê modifies one whatsmeow file,** `broadcast.go` (kept in `link/_whatsmeow-patch/`, the owner's
approval 2026-11-20), so a kid's status goes only to the people in Contatos. `link/patch-whatsmeow.sh`
builds the pinned whatsmeow with it (`go.mod` replaces the module with `link/.whatsmeow`). The modified
file stays MPL-2.0 and is published with every release in gabrielbr/oie-releases (`whatsmeow-broadcast.go`),
and Sobre says where. Bumping whatsmeow means re-applying the change to the new `broadcast.go`. Its
dependencies are BSD, MIT, Apache or ISC licensed, and a full list ships with the release.

## Spike results (2026-11-18)
- whatsmeow `v0.0.0-20261116172437-19d61352436f` has no tagged releases; each update is a pinned pseudo-version. It needs Go 1.26 or newer.
- SQLite through `modernc.org/sqlite` (pure Go) works with dialect `sqlite`, foreign keys on. A fresh store opens unpaired (`go test` in `link/`).
- `gomobile bind` with NDK r27c builds `oielink.aar`: 13.6 MB, with `libgojni.so` at 18.8 MB per architecture before APK compression.
- Pairing with a real phone works (the owner, 2026-11-19). The first real test found the contact list missing everyone but groups; fixed in v0.12.

## Before it ships
1. The message rule is tested with real chats (STATUS.md).
2. `WhatsmeowLink` implements `WhatsAppLink`. Every rule above has a test, where a test is possible.
3. ~~The release workflow builds the AAR (Go and the NDK in CI)~~ (v0.5).
4. ~~Ajuda › Sobre carries the whatsmeow notice~~ (v0.5).
5. A test on a spare WhatsApp number first, never the owner's main one.

## v0.41: the low-risk pass (the owner, 2026-11-21)
Other WhatsApp clients (nchat, wptui) use whatsmeow too, so switching clients changes nothing; behaviour is what matters. This pass:
- **Pace:** 4 s between sends and at most 20 in 10 minutes (L3).
- **The unread mark on the parent's line** (`MarkUnread`, v0.35) runs only when the parent turns it on (Ajustes › Sua conversa com {kid}). It's off by default, for existing installs too: no official client marks the account's own chat unread.
- **Posting statuses** stays opt-in, as before: Ajustes › Novidades › postar. The v0.37 patch is the most unusual thing Oiê does, so the switch stays off unless the parent wants it.
- **whatsmeow is current:** the pin (2026-11-16, `19d61352436f`) was upstream `main` on 2026-11-21. **Check it at least once a month** (`go list -m -json go.mau.fi/whatsmeow@main` in `link/`). Outdated protocol versions stand out more than any client choice. Moving the pin means re-applying `_whatsmeow-patch/broadcast.go` on the new commit.

## v0.42: the groups are kept
`Contacts()` asked WhatsApp for the parent's groups (`GetJoinedGroups`) on every reload: on connect, on each contacts burst and when Contatos opened. A refused ask dropped the groups silently, so the parent could only add people.
- The last good list is now reused for `GroupsRefresh` (10 minutes), or until a `JoinedGroup` or `GroupInfo` event marks it stale.
- A refused ask keeps the last good list and emits `groupsError` (the reason and how many groups were kept) for the problem report.

This also means fewer server queries, in the spirit of the low-risk pass.

## v0.43: contact cards
`ToIncoming` now reads a shared contact card (`ContactMessage`, or several in a `ContactsArrayMessage`) as kind `CONTACT`, with the card text. The app reads it only in the parent's own chat, from the parent's account, within 10 minutes of "/Tito adicionar" (`RealLink.contactCard`, `VCard`, `ParentCommand.addCard`; tested). Anywhere else the app treats it as before ("só abre no WhatsApp"). Nothing is sent to anyone but Oiê's answer in the parent's own chat (L2).

## v0.60: wrappers, housekeeping, and stickers with sound
- **`Unwrapped`** opens two wrappers whatsmeow's `UnwrapRaw` doesn't: `audioStickerMessage` (a sticker with sound) and `associatedChildMessage` (a photo or video in an album). The download uses the same unwrap.
- **`Housekeeping`** lists the field names that are never a message for the kid. They're dropped instead of showing "só abre no WhatsApp":
  - pins, keep-in-chat, poll votes;
  - encrypted reactions, comments and event replies;
  - history notices, key shares, the album's parent, call logs.
  - A message with nothing but context or keys is dropped too.
- **`What`:** on what's still UNSUPPORTED, `What` carries the field name for the problem report (`in: only in WhatsApp (locationMessage)`), never content.
- **Deletions:**
  - a message the kid could see becomes "Mensagem apagada";
  - one they couldn't is removed;
  - a deletion that comes before its message drops that message when it arrives (500 remembered, this session).

### Stickers with sound (WhatsApp beta, November 2026): the plan
WhatsApp is testing animated stickers with a sound track with some beta users, on Android and iOS. They arrive muted, a small icon says they have sound, and a tap plays it three times. In the protocol (whatsmeow's vendored proto):
- a `StickerMessage` gains a oneof `audio` holding an `AudioMessage`, with its own media key and path;
- it travels wrapped in `audioStickerMessage`.

What Oiê can do, in steps:
1. **v0.60, done:** show the sticker (it showed "só abre no WhatsApp"), moving as any animated sticker. The link marks it `soundSticker`.
2. **v0.62, done: play the sound.**
   - The link downloads the embedded `AudioMessage` on its own (`Download(id + "#sound")`, 5 MB at most), sealed next to the sticker.
   - Under the sticker, a speaker and "Com som"; a tap plays it three times, another stops it. Nothing plays by itself, and in quiet hours a tap does nothing.
   - The reaction sheet stays on the long press.
   - Not yet seen with a real one: the report logs `sticker sound: … KB`, or why it couldn't be fetched or played.
3. **Send one (the kid):**
   - "Fazer figurinha" gains "Com som": the kid picks a photo or short video and records up to a few seconds;
   - it goes as a sticker with its audio, built the way `BuildRevoke` builds revokes: upload the WebP and the Opus, and wrap them;
   - this needs testing against real WhatsApp clients first, because a sticker WhatsApp can't read looks broken on the family's phones.
4. **Saving a family sticker with sound** (v0.10's family stickers) keeps its sound.

Steps 3 and 4 wait for the owner's go-ahead. Until WhatsApp ships it to everyone, few family phones can send or play them.

## v0.61: an idle tablet, and catching up
The flow is in `docs/flows/staying-connected.md`.
- **The 30 days:** WhatsApp removes a linked device that hasn't connected for 30 days ([WhatsApp's help](https://faq.whatsapp.com/378279804439436/)). Oiê can't change that; it makes sure to connect. The Business help page adds that linked devices log out if the **phone** goes unused for over 14 days ([page](https://faq.whatsapp.com/647349420360876/)); nothing on the tablet can prevent that one.
- **`LinkRetry`** in `LinkService`: tries again by itself after whatsmeow gives up. "Connecting" for over 2 minutes counts as a drop.
- **`KeepLinkJob`:** about once an hour, if the service isn't running, it brings it back or connects for 3 minutes, then disconnects. It survives a restart. Android may space it out on an idle tablet, unless the parent chose "Deixar sempre ligado".
- **`StartAgain`:** listens again after a restart or an update.
- **`replaced`** is a drop, not a logout. `connectFailure`, `streamError` and `clientOutdated` go to the problem report, and so does how long ago the link was last up when WhatsApp removes the tablet.
- **`catchup.go`:** `SetCatchUp(since, own, chats)` before a new link sets how many days to ask for. `collect` keeps only those chats' messages from then on, if the account is the same; `handOver` sends them, oldest first, once 20 s pass without more.
- **How much WhatsApp sends** on a new link is up to the phone. The report says how many came.
