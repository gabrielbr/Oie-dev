# 0022 · After a new link of the same WhatsApp, Oiê brings the messages in between

- **Date:** 2026-12-27
- **Decided by:** the owner: "When reconnecting, we don't grab the gap between last connection and today. Can we have it?"
- **Before:** rule L6: Oiê ignored all of WhatsApp's history and showed nothing from before the link.
- **Decision:** when the tablet is linked again to the **same** WhatsApp, Oiê reads from the history the phone sends:
  - only the chats of the kid's contacts;
  - only what came after the tablet was last connected, 60 days at most;
  - through the same message rule as a live message, using when the parent had written at that point.
- **Never:** a first link's history, another WhatsApp's history, commands, contact cards, reactions or statuses from it. No notifications and no read marks for old messages.
- **What it costs:** asking the phone for more days than 1, only in this case. The history passes through the tablet's memory; what isn't the kid's is dropped there and never saved.
- **Revisit if:** the phone sends too little to be useful, or a message meant for the parent gets through.
