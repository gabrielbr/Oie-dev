package oielink

import (
	"encoding/json"
	"path/filepath"
	"testing"
	"time"

	"go.mau.fi/whatsmeow/proto/waCommon"
	"go.mau.fi/whatsmeow/proto/waE2E"
	"go.mau.fi/whatsmeow/proto/waHistorySync"
	"go.mau.fi/whatsmeow/proto/waWeb"
	"go.mau.fi/whatsmeow/store"
	"go.mau.fi/whatsmeow/types"
	"google.golang.org/protobuf/proto"
)

type rec struct{ events map[string]string }

func (r *rec) OnEvent(k, p string) { r.events[k] = p }

const day = int64(24 * 60 * 60 * 1000)

func hist(chat, id string, at int64, m *waE2E.Message) *waHistorySync.HistorySyncMsg {
	return &waHistorySync.HistorySyncMsg{Message: &waWeb.WebMessageInfo{
		Key:     &waCommon.MessageKey{RemoteJID: proto.String(chat), ID: proto.String(id), FromMe: proto.Bool(false)},
		Message: m, MessageTimestamp: proto.Uint64(uint64(at / 1000)),
	}}
}

func catching(t *testing.T, since int64, own string) (*Link, *rec) {
	t.Helper()
	r := &rec{events: map[string]string{}}
	k, err := Open(filepath.Join(t.TempDir(), "h.db"), r)
	if err != nil {
		t.Fatal(err)
	}
	me := types.NewJID("5511900000000", types.DefaultUserServer)
	k.c.Store.ID = &me
	k.SetCatchUp(since, own, "5511999990000@s.whatsapp.net,120363000000@g.us")
	t.Cleanup(func() { k.SetCatchUp(0, "", "") })
	return k, r
}

func handed(t *testing.T, k *Link, r *rec) []Incoming {
	t.Helper()
	if k.catch.timer != nil {
		k.catch.timer.Stop()
	}
	k.handOver()
	var out struct{ Messages []Incoming }
	if err := json.Unmarshal([]byte(r.events["history"]), &out); err != nil {
		t.Fatal(err)
	}
	return out.Messages
}

func text(s string) *waE2E.Message { return &waE2E.Message{Conversation: proto.String(s)} }

func TestCatchUpTakesOnlyTheKidsChatsAndOnlyTheGap(t *testing.T) {
	now := time.Now().UnixMilli() / 1000 * 1000
	k, r := catching(t, now-5*day, "5511900000000@s.whatsapp.net")
	vo, other := "5511999990000@s.whatsapp.net", "5511777770000@s.whatsapp.net"
	// Pieces come newest first; the app gets them oldest first.
	k.collect(&waHistorySync.HistorySync{Conversations: []*waHistorySync.Conversation{
		{ID: proto.String(vo), Messages: []*waHistorySync.HistorySyncMsg{hist(vo, "B", now-day, text("Tito, oi"))}},
		{ID: proto.String(other), Messages: []*waHistorySync.HistorySyncMsg{hist(other, "X", now-day, text("private"))}},
	}})
	k.collect(&waHistorySync.HistorySync{Conversations: []*waHistorySync.Conversation{
		{ID: proto.String(vo), Messages: []*waHistorySync.HistorySyncMsg{
			hist(vo, "A", now-3*day, &waE2E.Message{ImageMessage: &waE2E.ImageMessage{}}),
			hist(vo, "OLD", now-9*day, text("before")),
			hist(vo, "PIN", now-2*day, &waE2E.Message{PinInChatMessage: &waE2E.PinInChatMessage{}}),
		}},
	}})
	got := handed(t, k, r)
	if len(got) != 2 || got[0].ID != "A" || got[1].ID != "B" || got[1].Text != "Tito, oi" || got[0].At != now-3*day {
		t.Fatalf("got %+v", got)
	}
	if k.media["A"] == nil {
		t.Fatal("the photo must stay downloadable")
	}
}

func TestCatchUpFindsAChatByItsOtherAddress(t *testing.T) {
	now := time.Now().UnixMilli()
	k, r := catching(t, now-5*day, "5511900000000@s.whatsapp.net")
	lid := "123456789@lid"
	k.collect(&waHistorySync.HistorySync{Conversations: []*waHistorySync.Conversation{
		{ID: proto.String(lid), PnJID: proto.String("5511999990000@s.whatsapp.net"), Messages: []*waHistorySync.HistorySyncMsg{hist(lid, "L", now-day, text("oi"))}},
	}})
	if got := handed(t, k, r); len(got) != 1 || got[0].ChatAlt != "5511999990000@s.whatsapp.net" {
		t.Fatalf("got %+v", got)
	}
}

func TestCatchUpInAGroupKeepsWhoWrote(t *testing.T) {
	now := time.Now().UnixMilli()
	k, r := catching(t, now-5*day, "5511900000000@s.whatsapp.net")
	g := "120363000000@g.us"
	m := hist(g, "G", now-day, text("oi"))
	m.Message.Participant = proto.String("5511888880000@s.whatsapp.net")
	m.Message.PushName = proto.String("Lucas")
	k.collect(&waHistorySync.HistorySync{Conversations: []*waHistorySync.Conversation{{ID: proto.String(g), Messages: []*waHistorySync.HistorySyncMsg{m}}}})
	if got := handed(t, k, r); len(got) != 1 || got[0].Sender != "5511888880000@s.whatsapp.net" || got[0].SenderName != "Lucas" {
		t.Fatalf("got %+v", got)
	}
}

func TestCatchUpIgnoresAnotherWhatsAppAndAFirstLink(t *testing.T) {
	now := time.Now().UnixMilli()
	vo := "5511999990000@s.whatsapp.net"
	h := &waHistorySync.HistorySync{Conversations: []*waHistorySync.Conversation{{ID: proto.String(vo), Messages: []*waHistorySync.HistorySyncMsg{hist(vo, "A", now-day, text("oi"))}}}}
	for name, c := range map[string]struct {
		since int64
		own   string
	}{"another WhatsApp": {now - 5*day, "5511911111111@s.whatsapp.net"}, "first link": {0, ""}, "account unknown": {now - 5*day, ""}} {
		k, _ := catching(t, c.since, c.own)
		k.collect(h)
		if len(k.catch.got) != 0 || k.catch.timer != nil {
			t.Fatalf("%s: history must be ignored", name)
		}
	}
}

func TestCatchUpDays(t *testing.T) {
	now := 100 * day
	for since, want := range map[int64]uint32{0: 1, now: 1, now - day/2: 2, now - 10*day: 12, now - 99*day: MaxCatchUpDays} {
		if got := CatchUpDays(since, now); got != want {
			t.Fatalf("since %d: %d, want %d", since, got, want)
		}
	}
	k, _ := catching(t, 0, "")
	if store.DeviceProps.HistorySyncConfig.GetRecentSyncDaysLimit() != 1 {
		t.Fatal("a first link asks for 1 day")
	}
	k.SetCatchUp(time.Now().UnixMilli()-10*day, "x", "")
	if d := store.DeviceProps.HistorySyncConfig.GetRecentSyncDaysLimit(); d != 12 {
		t.Fatalf("got %d days", d)
	}
}
