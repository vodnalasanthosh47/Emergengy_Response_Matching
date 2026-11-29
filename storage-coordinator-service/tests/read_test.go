package tests

import (
	"errors"
	"net/http"
	"testing"
	"time"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/cluster"
	"storage-coordinator-service/services/data"
)

func TestShardForIsStableAndInRange(t *testing.T) {
	for _, key := range []string{"request:ab12cd34:u1", "resource:tdr1w:u2", "email:9f8e7d6c:x"} {
		a, err := data.ShardFor(key, 3)
		if err != nil || a < 0 || a > 2 {
			t.Fatalf("%s: %d, %v", key, a, err)
		}
		if b, _ := data.ShardFor(key, 3); a != b {
			t.Errorf("%s: %d then %d", key, a, b)
		}
	}
}

// Only the routing token decides the shard: same token, same shard, whatever the rest says.
func TestShardForUsesOnlyTheToken(t *testing.T) {
	a, _ := data.ShardFor("resource:tdr1w:aaa", 3)
	b, _ := data.ShardFor("organisation:tdr1w:bbb", 3)
	if a != b {
		t.Errorf("same token, different shards: %d vs %d", a, b)
	}
}

func TestShardForRejectsBadKeys(t *testing.T) {
	for _, key := range []string{"", "nocolons", "a:b", ":tok:id", "a::id", "a:tok:"} {
		if _, err := data.ShardFor(key, 3); !errors.Is(err, cluster.ErrBadRequest) {
			t.Errorf("%q: got %v", key, err)
		}
	}
}

// electWith registers storage-0-a at a fake node and makes it shard 0's primary.
func electWith(t *testing.T, c *cluster.Cluster, a *fakeNode) {
	t.Helper()
	registerAt(t, c, "storage-0-a", 0, 0, a)
	if _, err := c.ForceElect(0); err != nil {
		t.Fatal(err)
	}
}

func TestReadGoesToPrimary(t *testing.T) {
	c := newTestCluster(newClock())
	a := newFakeNode(t)
	electWith(t, c, a)
	key := keyInShard(t, 0)
	a.store(key, `{"key":"`+key+`","version":3}`)
	h := newTestServer(c)

	rec := call(t, h, http.MethodGet, "/internal/data/"+key, "")
	if rec.Code != http.StatusOK || rec.Body.String() != `{"key":"`+key+`","version":3}` {
		t.Errorf("got %d %s", rec.Code, rec.Body)
	}
	if rec := call(t, h, http.MethodGet, "/internal/data/"+keyInShard(t, 0)+"x", ""); rec.Code != http.StatusNotFound {
		t.Errorf("missing key: got %d", rec.Code)
	}
}

// PENDING nodes may be missing writes: with no primary the shard is unavailable, even though
// a node is up.
func TestReadWithoutPrimaryIs503(t *testing.T) {
	c := newTestCluster(newClock())
	registerAt(t, c, "storage-0-b", 0, 0, newFakeNode(t))

	rec := call(t, newTestServer(c), http.MethodGet, "/internal/data/"+keyInShard(t, 0), "")
	if rec.Code != http.StatusServiceUnavailable {
		t.Errorf("got %d", rec.Code)
	}
}

// The primary's server is gone: the read fails over to nothing (no ACTIVE replica yet), the
// primary is marked DOWN at once instead of after 6 s, and an election opens.
func TestUnreachablePrimaryIsMarkedDown(t *testing.T) {
	c := newTestCluster(newClock())
	a := newFakeNode(t)
	electWith(t, c, a)
	a.Close()

	rec := call(t, newTestServer(c), http.MethodGet, "/internal/data/"+keyInShard(t, 0), "")
	if rec.Code != http.StatusServiceUnavailable {
		t.Errorf("got %d", rec.Code)
	}
	if n := node(t, c, "storage-0-a"); n.State != models.StateDown {
		t.Errorf("primary: %+v", n)
	}
	if s := shard(c, 0); s.Primary != "" || s.Election == nil {
		t.Errorf("shard: %+v", s)
	}
}

// A primary that answers 500 (say its mongod is down) is alive: no markDown, just a 503.
func TestFailingPrimaryIsNotMarkedDown(t *testing.T) {
	c := newTestCluster(newClock())
	a := newFakeNode(t)
	electWith(t, c, a)
	a.set(func(f *fakeNode) { f.readStatus = http.StatusInternalServerError })

	rec := call(t, newTestServer(c), http.MethodGet, "/internal/data/"+keyInShard(t, 0), "")
	if rec.Code != http.StatusServiceUnavailable {
		t.Errorf("got %d", rec.Code)
	}
	if n := node(t, c, "storage-0-a"); n.State != models.StateActive {
		t.Errorf("primary: %+v", n)
	}
}

func TestReadBadKeyIs400(t *testing.T) {
	rec := call(t, newTestServer(newTestCluster(newClock())), http.MethodGet, "/internal/data/nocolons", "")
	if rec.Code != http.StatusBadRequest {
		t.Errorf("got %d", rec.Code)
	}
}

// When storage-0-a is elected, the Coordinator tells it the new term.
func TestPromotionPushesTerm(t *testing.T) {
	c := newTestCluster(newClock())
	nodes := data.NewNodeAPI(testToken)
	c.OnPromote(func(address string, term int64) { _ = nodes.PushTerm(t.Context(), address, term) })
	a := newFakeNode(t)
	electWith(t, c, a)

	select {
	case term := <-a.terms:
		if want := shard(c, 0).Term; term != want {
			t.Errorf("pushed %d, shard term %d", term, want)
		}
	case <-time.After(2 * time.Second):
		t.Fatal("no term was pushed")
	}
}
