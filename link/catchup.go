package oielink

import (
	"context"
	"sort"
	"strings"
	"sync"
	"time"

	"go.mau.fi/whatsmeow/proto/waHistorySync"
	"go.mau.fi/whatsmeow/proto/waWeb"
	"go.mau.fi/whatsmeow/store"
	"go.mau.fi/whatsmeow/types"
	"go.mau.fi/whatsmeow/types/events"
	"google.golang.org/protobuf/proto"
)

// Catching up after a new link (v0.61, docs/flows/staying-connected.md). When WhatsApp removed the
// tablet and the parent links the same WhatsApp again, the phone sends its recent history. Oiê reads
// from it only the kid's chats, and only what came after the tablet was last connected. In every
// other case history is ignored, as before (rule L6).

// CatchUpQuiet is how long after the last piece of history Oiê waits for another before handing it over.
const CatchUpQuiet = 20 * time.Second

// MaxCatchUpDays is the most Oiê ever asks for.
const MaxCatchUpDays = 60

type catchUp struct {
	mu    sync.Mutex
	since int64 // epoch millis; 0 = off
	own   string
	chats map[string]bool
	got   map[string]Incoming // by chat and id
	timer *time.Timer
}

// CatchUpDays is how many days of history to ask WhatsApp for, to cover from since to now.
func CatchUpDays(since, now int64) uint32 {
	if since <= 0 || since >= now {
		return 1
	}
	d := (now-since)/(24*60*60*1000) + 2
	if d > MaxCatchUpDays {
		d = MaxCatchUpDays
	}
	return uint32(d)
}

// SetCatchUp says what to take from the history of the next new link: messages from sinceMillis on, in
// chats (ids, comma separated), and only if the WhatsApp linked is own. 0 turns it off. Call before Connect.
func (k *Link) SetCatchUp(sinceMillis int64, own, chats string) {
	days := CatchUpDays(sinceMillis, time.Now().UnixMilli())
	store.DeviceProps.HistorySyncConfig.FullSyncDaysLimit = proto.Uint32(days)
	store.DeviceProps.HistorySyncConfig.RecentSyncDaysLimit = proto.Uint32(days)
	k.catch.mu.Lock()
	defer k.catch.mu.Unlock()
	k.catch.since, k.catch.own, k.catch.got = sinceMillis, own, map[string]Incoming{}
	k.catch.chats = map[string]bool{}
	for _, c := range strings.Split(chats, ",") {
		if c != "" {
			k.catch.chats[c] = true
		}
	}
}

// collect keeps what counts from one piece of history and hands everything over once it's quiet.
func (k *Link) collect(h *waHistorySync.HistorySync) {
	defer k.guard("collect", nil)
	c := &k.catch
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.since <= 0 || c.own == "" || k.OwnChat() != c.own {
		return
	}
	for _, conv := range h.GetConversations() {
		id, alt := k.addresses(conv)
		if id.IsEmpty() || !(c.chats[id.String()] || (!alt.IsEmpty() && c.chats[alt.String()])) {
			continue
		}
		for _, hm := range conv.GetMessages() {
			w := hm.GetMessage()
			if w == nil || int64(w.GetMessageTimestamp())*1000 < c.since {
				continue
			}
			in, ok := k.fromHistory(id, alt, w)
			if ok {
				c.got[in.Chat+"|"+in.ID] = in
			}
		}
	}
	if c.timer != nil {
		c.timer.Stop()
	}
	c.timer = time.AfterFunc(CatchUpQuiet, k.handOver)
}

// addresses gives a conversation's id and its other address (phone number or LID), if known.
func (k *Link) addresses(conv *waHistorySync.Conversation) (id, alt types.JID) {
	id, err := types.ParseJID(conv.GetID())
	if err != nil {
		return types.EmptyJID, types.EmptyJID
	}
	id = id.ToNonAD()
	for _, s := range []string{conv.GetPnJID(), conv.GetLidJID()} {
		if j, err := types.ParseJID(s); s != "" && err == nil && j.ToNonAD() != id {
			return id, j.ToNonAD()
		}
	}
	return id, k.otherAddress(id)
}

// otherAddress is a person's phone number for a LID, or the LID for a phone number; empty if unknown.
func (k *Link) otherAddress(j types.JID) types.JID {
	if k.c.Store.LIDs == nil {
		return types.EmptyJID
	}
	var o types.JID
	switch j.Server {
	case types.HiddenUserServer:
		o, _ = k.c.Store.LIDs.GetPNForLID(context.Background(), j)
	case types.DefaultUserServer:
		o, _ = k.c.Store.LIDs.GetLIDForPN(context.Background(), j)
	}
	return o.ToNonAD()
}

// fromHistory turns one message of the history into what the app gets for a live one.
func (k *Link) fromHistory(chat, alt types.JID, w *waWeb.WebMessageInfo) (Incoming, bool) {
	var e *events.Message
	e, err := k.c.ParseWebMessage(chat, w)
	if err != nil {
		return Incoming{}, false
	}
	if e.Info.IsGroup && !e.Info.IsFromMe {
		e.Info.SenderAlt = k.otherAddress(e.Info.Sender.ToNonAD())
	}
	in, ok := ToIncoming(e.Info, e.Message)
	if !ok || in.Status || in.Kind == "REACTION" {
		return Incoming{}, false
	}
	if !e.Info.IsGroup && !alt.IsEmpty() {
		in.ChatAlt = alt.String()
	}
	if own := k.c.Store.ID; own != nil {
		in.SelfChat = IsSelfChat(chat, *own, k.c.Store.LID)
	}
	if d := downloadable(Unwrapped(e.Message)); d != nil {
		k.remember(in.ID, d)
	}
	return in, true
}

// handOver sends everything collected so far, oldest first. A later piece of history sends it all
// again, complete; the app keeps each message once.
func (k *Link) handOver() {
	defer k.guard("handOver", nil)
	k.catch.mu.Lock()
	out := make([]Incoming, 0, len(k.catch.got))
	for _, in := range k.catch.got {
		out = append(out, in)
	}
	k.catch.mu.Unlock()
	sort.Slice(out, func(i, j int) bool {
		if out[i].At != out[j].At {
			return out[i].At < out[j].At
		}
		return out[i].ID < out[j].ID
	})
	k.emit("history", map[string]any{"messages": out})
}
