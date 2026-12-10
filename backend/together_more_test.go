package main

import (
	"encoding/json"
	"io"
	"net/http"
	"strings"
	"testing"

	"github.com/aarush-io/melo/backend/protocol"
)

func TestHostLeavingCanHandTheRoomOn(t *testing.T) {
	ts := setupTestServer()
	defer ts.Close()

	host := createRoom(t, ts, `{"userId":"h","deviceId":"h","displayName":"Host"}`)
	guest := joinRoom(t, ts, host.Code, "g")
	guestWS := dialRoom(t, ts, host.Code, guest.Token)
	defer guestWS.Close()
	readUntil(t, guestWS, protocol.FrameWelcome)

	target := ts.URL + "/api/parties/" + host.Code + "/leave?handTo=" + guest.You["memberId"].(string)
	if res, raw := postJSON(t, target, "", host.Token); res.StatusCode != http.StatusOK {
		t.Fatalf("leave: %d %s", res.StatusCode, raw)
	}
	waitMembers(t, guestWS, func(members []interface{}) bool {
		return len(members) == 1 && members[0].(map[string]interface{})["isHost"] == true
	})
	// The new host moves the music.
	_ = guestWS.WriteJSON(map[string]interface{}{"type": "control", "action": "pause", "positionMs": 1000})
	if state := readUntil(t, guestWS, protocol.FrameState); state["playback"] == nil {
		t.Fatalf("expected a state frame, got %v", state)
	}
}

func TestHostPassesTheRoomOnWithoutLeaving(t *testing.T) {
	ts := setupTestServer()
	defer ts.Close()

	host := createRoom(t, ts, `{"userId":"h","deviceId":"h","displayName":"Host"}`)
	guest := joinRoom(t, ts, host.Code, "g")
	hostWS := dialRoom(t, ts, host.Code, host.Token)
	defer hostWS.Close()
	readUntil(t, hostWS, protocol.FrameWelcome)

	_ = hostWS.WriteJSON(map[string]interface{}{"type": "control", "action": "setHost", "memberId": guest.You["memberId"]})
	// The first members frame may be this socket's own arrival; read until the change shows.
	passed := false
	for i := 0; i < 3 && !passed; i++ {
		members := readUntil(t, hostWS, protocol.FrameMembers)["members"].([]interface{})
		passed = true
		for _, raw := range members {
			m := raw.(map[string]interface{})
			if (m["memberId"] == guest.You["memberId"]) != (m["isHost"] == true) {
				passed = false
			}
		}
	}
	if !passed {
		t.Fatal("expected only the guest to be host")
	}
	// The old host is a listener now.
	_ = hostWS.WriteJSON(map[string]interface{}{"type": "control", "action": "pause"})
	if frame := readUntil(t, hostWS, protocol.FrameError); frame["error"] != "host_only" {
		t.Fatalf("expected host_only, got %v", frame)
	}
}

func TestRoomComesBackUnderItsCode(t *testing.T) {
	ts := setupTestServer()
	defer ts.Close()

	room := createRoom(t, ts, `{"userId":"h","deviceId":"h","displayName":"Host","code":"abc234"}`)
	if room.Code != "ABC234" {
		t.Fatalf("expected the asked-for code, got %s", room.Code)
	}
	res, raw := postJSON(t, ts.URL+"/api/parties", `{"userId":"x","deviceId":"x","displayName":"X","code":"ABC234"}`, "")
	if res.StatusCode != http.StatusConflict || !strings.Contains(string(raw), "code_taken") {
		t.Fatalf("expected code_taken, got %d %s", res.StatusCode, raw)
	}
}

func TestQueueSaysWhoAddedEachSong(t *testing.T) {
	ts := setupTestServer()
	defer ts.Close()

	host := createRoom(t, ts, `{"userId":"h","deviceId":"h","displayName":"Host"}`)
	guest := joinRoom(t, ts, host.Code, "Guest")
	hostWS := dialRoom(t, ts, host.Code, host.Token)
	defer hostWS.Close()
	guestWS := dialRoom(t, ts, host.Code, guest.Token)
	defer guestWS.Close()
	readUntil(t, hostWS, protocol.FrameWelcome)
	readUntil(t, guestWS, protocol.FrameWelcome)

	track := func(id string, filler bool) map[string]interface{} {
		return map[string]interface{}{"videoId": id, "title": id, "fromAutoplay": filler, "addedBy": "Someone else"}
	}
	_ = hostWS.WriteJSON(map[string]interface{}{"type": "control", "action": "setQueue", "queueIndex": 0,
		"queue": []interface{}{track("a", false), track("b", true)}})
	readUntil(t, hostWS, protocol.FrameQueue)
	_ = guestWS.WriteJSON(map[string]interface{}{"type": "control", "action": "queueAdd",
		"tracks": []interface{}{track("c", false)}})
	readUntil(t, hostWS, protocol.FrameQueue)
	activity := readUntil(t, hostWS, protocol.FrameActivity)
	if activity["byId"] != guest.You["memberId"] {
		t.Fatalf("expected the guest's id on the activity, got %v", activity)
	}
	// The host republishing its queue keeps the guest's name on the guest's song.
	_ = hostWS.WriteJSON(map[string]interface{}{"type": "control", "action": "setQueue", "queueIndex": 0,
		"queue": []interface{}{track("a", false), track("c", false), track("b", true)}})
	items := readUntil(t, hostWS, protocol.FrameQueue)["queue"].(map[string]interface{})["items"].([]interface{})
	got := map[string]interface{}{}
	for _, raw := range items {
		m := raw.(map[string]interface{})
		got[m["videoId"].(string)] = m["addedBy"]
	}
	if got["a"] != "Host" || got["c"] != "Guest" || got["b"] != nil {
		t.Fatalf("unexpected names: %v", got)
	}
}

func TestPreviewShowsTheRoom(t *testing.T) {
	ts := setupTestServer()
	defer ts.Close()

	host := createRoom(t, ts, `{"userId":"h","deviceId":"h","displayName":"Host","name":"Late night"}`)
	hostWS := dialRoom(t, ts, host.Code, host.Token)
	defer hostWS.Close()
	readUntil(t, hostWS, protocol.FrameWelcome)
	_ = hostWS.WriteJSON(map[string]interface{}{"type": "control", "action": "setTrack", "positionMs": 0, "isPlaying": true,
		"track": map[string]interface{}{"videoId": "a", "title": "Song A", "artist": "Artist A"}})
	readUntil(t, hostWS, protocol.FrameState)

	res, err := http.Get(ts.URL + "/api/parties/" + host.Code + "/preview")
	if err != nil {
		t.Fatal(err)
	}
	raw, _ := io.ReadAll(res.Body)
	res.Body.Close()
	var preview map[string]interface{}
	_ = json.Unmarshal(raw, &preview)
	if preview["name"] != "Late night" || preview["trackTitle"] != "Song A" || preview["isPlaying"] != true {
		t.Fatalf("unexpected preview: %s", raw)
	}
}

func TestAssetLinksNameTheApp(t *testing.T) {
	ts := setupTestServer()
	defer ts.Close()

	res, err := http.Get(ts.URL + "/.well-known/assetlinks.json")
	if err != nil {
		t.Fatal(err)
	}
	var links []map[string]interface{}
	_ = json.NewDecoder(res.Body).Decode(&links)
	res.Body.Close()
	if len(links) != 1 || res.Header.Get("Content-Type") != "application/json" {
		t.Fatalf("unexpected asset links: %v", links)
	}
	target := links[0]["target"].(map[string]interface{})
	if target["package_name"] != "in.melo" || len(target["sha256_cert_fingerprints"].([]interface{})) != 1 {
		t.Fatalf("unexpected target: %v", target)
	}
}

// waitMembers reads members frames until one passes [ok]; the first may be a socket's own arrival.
func waitMembers(t *testing.T, ws interface {
	ReadJSON(v interface{}) error
}, ok func([]interface{}) bool) {
	t.Helper()
	for i := 0; i < 20; i++ {
		var frame map[string]interface{}
		if err := ws.ReadJSON(&frame); err != nil {
			t.Fatalf("read: %v", err)
		}
		if frame["type"] == protocol.FrameMembers && ok(frame["members"].([]interface{})) {
			return
		}
	}
	t.Fatal("the expected members never arrived")
}
