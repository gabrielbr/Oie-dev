# Flow: staying connected, and catching up (v0.61)

The owner, 2026-12-27: "Sometimes, when staying idle for too long I need to reconnect. Can we avoid this? Or make it longer? When reconnecting, we don't grab the gap between last connection and today. Can we have it?"

- **Actors:** the tablet, mostly. The parent answers one question, once. The kid does nothing.
- **Job:** when the tablet sat in a drawer, I want it to still work and to show what the family wrote, so nobody has to fix it and no message is lost.
- **Success:** the parent scans a QR code once, not every month; after a new link, the kid finds the messages from the days in between.

## Why it happened
- WhatsApp removes a linked device that hasn't connected for **30 days**. That limit is WhatsApp's; Oiê can't make it longer, only make sure it connects long before.
- Android stops Oiê when the tablet sits idle, and Oiê didn't come back by itself: not after 8 failed tries, not after the tablet restarted, not after an update.

## A. Staying connected (no one does anything)
| When | What Oiê does |
|---|---|
| The connection drops | whatsmeow tries 8 times (L5), then Oiê tries after 1, 2, 5, 10, 15 and then every 30 minutes |
| The screen turns on, or the internet comes back | tries at once |
| The tablet restarts, or Oiê updates | starts listening again |
| Android stopped Oiê | wakes about once an hour, connects, takes what's waiting, and goes back to sleep |
| WhatsApp says another connection took over | treated as a drop, not as a logout |

## B. The one question for the parent
- **Where:** Ajustes › Conexão, under "Conectado ao WhatsApp de {Ana}", only while Android may still turn Oiê off.
- **What it says:** "O Android pode desligar o Oiê quando o tablet fica parado. Depois de 30 dias sem conectar, o WhatsApp pede para conectar de novo."
- **Button:** "Deixar sempre ligado" → Android's own question → Allow: the text and the button go away. Deny or Back: they stay, nothing nags.

## C. Catching up after a new link
1. The parent links again (QR), with the **same** WhatsApp.
2. WhatsApp sends its recent history. Oiê takes only the kid's contacts and only what came after it last was connected (60 days at most).
3. Conexão says "Trazendo o que chegou enquanto o Oiê estava desconectado…" until it's done.
4. The messages enter the chats as new, in order, under their own day lines.

| Branch | What happens |
|---|---|
| First link ever | nothing from before the link, as always (L6) |
| Another WhatsApp (the other parent's) | nothing: those are someone else's chats |
| A message the rule keeps for the parent | stays with the parent; the rule uses when the parent wrote *at that point*, not only the last time |
| Commands ("/Tito parar"), contact cards, reactions, statuses in the history | never acted on, never shown |
| Already on the tablet | kept once (v0.59) |
| A photo or video WhatsApp no longer keeps | the message shows, the picture doesn't |
| Notifications | none for the history, and no read marks sent for it |
| Still linked, only offline | WhatsApp keeps the messages and delivers them itself on the next connection |

## Flow review (ux-user-flows §13)
- 1 Job, 2 Entries, 3 Happy path ✅ no steps for the kid, one tap for the parent.
- 4 Branches ✅ table above. 5 States ✅ limited / always on / catching up / done.
- 6 Errors ✅ nothing to fix by hand; if history never comes, the line leaves after 3 minutes.
- 7 Control ✅ Android's own setting takes the permission back. 8–10 ✅.
- 11 Conventions ✅ the system dialog is Android's. 12 Speed ✅ in the background.
- 13 Accessibility ✅ text and a 56dp button. 14 Ethics ✅ says why, asked once in place, no pop-up.
- 15 Evidence 🟡 how many days WhatsApp really sends on a new link has to be seen on the owner's tablet; the problem report says how many came.
