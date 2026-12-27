# Roadmap

Ideas and planned work. When something ships, move it into the docs.

- Calls from the kid's tablet (not possible through the linked-device bridge; decision 0001).

## Next (v1)
1. Check the "meant for the kid" rule in real use (the owner chose to test it live, 2026-11-19, and the rule test tool was removed in v0.12).
2. ~~Draw the remaining states~~ (done in prototype v0.2).
3. ~~Build the Compose app shell~~ (v0.1, sample data). Persistence, photos, sticker images, receiving and self-update are done (v0.2–v0.4). Next: the real WhatsApp link on whatsmeow (decision 0003, `docs/whatsapp-link.md`), once item 1 is decided.
4. Test with 3–5 kids and 3–5 parents; check on a real tablet with TalkBack and large text.
5. Decide distribution (Play or a direct APK with SHA256SUMS).

## Next
- Check with Tito whether a weekday on the day line ("Quarta") reads as this week's; past 3 days a date may be clearer (v0.58 audit, evidence item 15).
- Confirm with the owner that the group opens on v0.59 (issues #88, #90), then close both issues.

- See on the owner's tablet, the next time WhatsApp asks for a new link, how many days came back (the problem report's "catch up" line, v0.61).

## Later
- Stickers with sound (WhatsApp beta, 2026): play their sound (step 2), let the kid make one (step 3); plan in docs/whatsapp-link.md, "v0.60". Waits for the owner's go-ahead.
- Material 3 Expressive across the app: done in v0.52 (decision 0018). Next, when Material's Expressive APIs leave "experimental": drop the opt-in and re-check the screens.

- A paperclip icon in the Gabriel core set for Anexar (v0.38 uses the set's plus, with the word on the tablet).
- If the kid finds the chat's hold-to-record and the card's tap-to-send confusing side by side, offer one gesture everywhere (v0.38 flow, evidence item 15).
- The Oiê sticker words are drawn into each sticker; "Boa noite" sits smaller than the others. Redraw it at the same size (an asset change in 01 Brand/stickers).
- Link with a phone-number code as well as the QR (WhatsApp supports it; the link library has PairWithCode). For the owner to decide.
- A backspace icon in the Gabriel core set, for the PIN keypad (the key says "Apagar" until then).
- "Escrevendo…" while family types: left out in v0.33, because it needs the parent to show as online (rule L7).
- A family reaction could notify the kid (v0.33 keeps them quiet).
- Calls from the tablet (not possible through the linked-device bridge; decision 0001).
- A "for family" page on oie.app (how to start a message to the kid).

