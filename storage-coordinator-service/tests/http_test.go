package tests

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"

	"storage-coordinator-service/models"
)

func TestHTTPRegisterThenHeartbeat(t *testing.T) {
	h := newTestServer(newTestCluster(newClock()))

	rec := call(t, h, http.MethodPost, "/internal/nodes/register",
		`{"nodeId":"s0-a","shardId":0,"address":"http://s0-a:8081","term":0,"consistentUpTo":null}`)
	if rec.Code != http.StatusOK {
		t.Fatalf("register: %d %s", rec.Code, rec.Body)
	}
	var resp models.MembershipResponse
	_ = json.Unmarshal(rec.Body.Bytes(), &resp)
	if resp.State != models.StatePending {
		t.Errorf("got %+v", resp)
	}

	if rec := call(t, h, http.MethodPost, "/internal/nodes/heartbeat", `{"nodeId":"s0-a","term":0}`); rec.Code != http.StatusOK {
		t.Errorf("heartbeat: %d %s", rec.Code, rec.Body)
	}
}

func TestHTTPErrors(t *testing.T) {
	h := newTestServer(newTestCluster(newClock()))
	cases := []struct {
		method, path, body string
		want               int
	}{
		{http.MethodPost, "/internal/nodes/register", `{"nodeId":"n","shardId":9,"address":"a"}`, 400},
		{http.MethodPost, "/internal/nodes/register", `not json`, 400},
		{http.MethodPost, "/internal/nodes/heartbeat", `{"nodeId":"ghost"}`, 404},
		{http.MethodGet, "/internal/nodes/register", "", 405},
		{http.MethodGet, "/internal/nope", "", 404},
	}
	for _, c := range cases {
		if rec := call(t, h, c.method, c.path, c.body); rec.Code != c.want {
			t.Errorf("%s %s %s: got %d, want %d", c.method, c.path, c.body, rec.Code, c.want)
		}
	}
}

func TestHTTPClusterView(t *testing.T) {
	h := newTestServer(newTestCluster(newClock()))
	call(t, h, http.MethodPost, "/internal/nodes/register", `{"nodeId":"n","shardId":1,"address":"a"}`)

	rec := call(t, h, http.MethodGet, "/internal/cluster", "")
	var v models.ClusterView
	if err := json.Unmarshal(rec.Body.Bytes(), &v); err != nil {
		t.Fatal(err)
	}
	if len(v.Shards) != 3 || len(v.Nodes) != 1 || v.Nodes[0].ShardID != 1 {
		t.Errorf("got %+v", v)
	}
}

func TestHTTPNeedsToken(t *testing.T) {
	h := newTestServer(newTestCluster(newClock()))
	for _, path := range []string{"/internal/cluster", "/internal/nodes/heartbeat"} {
		rec := httptest.NewRecorder()
		h.ServeHTTP(rec, httptest.NewRequest(http.MethodPost, path, nil))
		if rec.Code != http.StatusUnauthorized {
			t.Errorf("%s: got %d", path, rec.Code)
		}
	}
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/health", nil))
	if rec.Code != http.StatusOK {
		t.Errorf("/health: got %d", rec.Code)
	}
}

func TestHTTPForceElect(t *testing.T) {
	c := newTestCluster(newClock())
	h := newTestServer(c)

	if rec := call(t, h, http.MethodPost, "/internal/admin/force-elect/0", ""); rec.Code != http.StatusConflict {
		t.Errorf("no candidates: %d %s", rec.Code, rec.Body)
	}
	if rec := call(t, h, http.MethodPost, "/internal/admin/force-elect/x", ""); rec.Code != http.StatusBadRequest {
		t.Errorf("bad id: %d", rec.Code)
	}
	if rec := call(t, h, http.MethodPost, "/internal/admin/force-elect/9", ""); rec.Code != http.StatusBadRequest {
		t.Errorf("out of range: %d", rec.Code)
	}

	register(t, c, "storage-0-b", 0, 0)
	rec := call(t, h, http.MethodPost, "/internal/admin/force-elect/0", "")
	if rec.Code != http.StatusOK {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	var body struct{ Primary string }
	_ = json.Unmarshal(rec.Body.Bytes(), &body)
	if body.Primary != "storage-0-b" {
		t.Errorf("got %s", rec.Body)
	}
}
