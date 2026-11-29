package tests

import (
	"encoding/json"
	"errors"
	"net/http"
	"testing"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/cluster"
)

// shardZero is shard 0 with storage-0-a as primary and storage-0-b as a replica.
type shardZero struct {
	c     *cluster.Cluster
	store *memStore
	a, b  *fakeNode
	h     http.Handler
	term  int64 // shard term once set up
}

// newShardZero elects storage-0-a, then makes storage-0-b SYNCING, and ACTIVE unless syncing.
func newShardZero(t *testing.T, syncing bool) *shardZero {
	t.Helper()
	z := &shardZero{store: &memStore{}, a: newFakeNode(t), b: newFakeNode(t)}
	z.c = newClusterWithStore(newClock(), z.store)
	registerAt(t, z.c, "storage-0-a", 0, 0, z.a)
	registerAt(t, z.c, "storage-0-b", 0, 0, z.b)
	if _, err := z.c.ForceElect(0); err != nil {
		t.Fatal(err)
	}
	z.term = shard(z.c, 0).Term
	if err := z.c.StartSyncing("storage-0-b"); err != nil {
		t.Fatal(err)
	}
	if !syncing {
		if err := z.c.FinishSyncing("storage-0-b", z.term); err != nil {
			t.Fatal(err)
		}
	}
	z.h = newTestServer(z.c)
	return z
}

func (z *shardZero) put(t *testing.T, key, body string) (int, string) {
	t.Helper()
	rec := call(t, z.h, http.MethodPut, "/internal/data/"+key, body)
	return rec.Code, rec.Body.String()
}

const createBody = `{"value":{"type":"water"},"indexes":{"collection":"request"},"expectedVersion":0}`

// The happy path: 0-a applies the write, 0-b gets the same record, both with X-Term,
// and lastAckTerm is saved before the 200.
func TestWriteGoesToPrimaryThenReplica(t *testing.T) {
	z := newShardZero(t, false)
	key := keyInShard(t, 0)

	code, body := z.put(t, key, createBody)
	if code != http.StatusOK {
		t.Fatalf("got %d %s", code, body)
	}
	var doc struct{ Version int64 }
	_ = json.Unmarshal([]byte(body), &doc)
	if doc.Version != 1 {
		t.Errorf("version: %d", doc.Version)
	}

	aw, bw := z.a.received(), z.b.received()
	if len(aw) != 1 || aw[0].mode != "cas" || aw[0].term != z.term {
		t.Errorf("primary got %+v", aw)
	}
	if len(bw) != 1 || bw[0].mode != "replicate" || bw[0].term != z.term || bw[0].body != body {
		t.Errorf("replica got %+v, want body %s", bw, body)
	}
	if got := z.store.shard(0).LastAckTerm; got == nil || *got != z.term {
		t.Errorf("saved lastAckTerm %v, want %d", got, z.term)
	}
}

// A stale expectedVersion: 0-a says 409, which goes back unchanged. Nothing is replicated.
func TestWriteConflictPassesThrough(t *testing.T) {
	z := newShardZero(t, false)
	ackBefore := *shard(z.c, 0).LastAckTerm

	code, _ := z.put(t, keyInShard(t, 0), `{"value":{},"expectedVersion":5}`)
	if code != http.StatusConflict {
		t.Errorf("got %d", code)
	}
	if n := len(z.b.received()); n != 0 {
		t.Errorf("replica got %d writes", n)
	}
	if *shard(z.c, 0).LastAckTerm != ackBefore {
		t.Error("lastAckTerm changed for a write that was not acknowledged")
	}
}

func TestWriteWithoutPrimaryIs503(t *testing.T) {
	c := newTestCluster(newClock())
	rec := call(t, newTestServer(c), http.MethodPut, "/internal/data/"+keyInShard(t, 0), createBody)
	if rec.Code != http.StatusServiceUnavailable {
		t.Errorf("got %d", rec.Code)
	}
}

// 0-a is gone: the write fails with 503, and ACTIVE replica 0-b takes over at once
// (term +1 for losing 0-a, +1 for the new primary). The caller's retry then succeeds.
func TestUnreachablePrimaryPromotesReplica(t *testing.T) {
	z := newShardZero(t, false)
	z.a.Close()
	key := keyInShard(t, 0)

	if code, _ := z.put(t, key, createBody); code != http.StatusServiceUnavailable {
		t.Fatalf("got %d", code)
	}
	if s := shard(z.c, 0); s.Primary != "storage-0-b" || s.Term != z.term+2 {
		t.Errorf("got %+v", s)
	}
	if code, body := z.put(t, key, createBody); code != http.StatusOK {
		t.Errorf("retry: %d %s", code, body)
	}
}

// 0-b misses the write: it is marked DOWN, the term goes up, 0-a is told the new term, and
// only then is the write acknowledged, with the new term saved as lastAckTerm.
func TestReplicaThatMissesWriteIsFencedOff(t *testing.T) {
	z := newShardZero(t, false)
	z.b.set(func(f *fakeNode) { f.putStatus = http.StatusInternalServerError })

	if code, body := z.put(t, keyInShard(t, 0), createBody); code != http.StatusOK {
		t.Fatalf("got %d %s", code, body)
	}
	want := z.term + 1
	if n := node(t, z.c, "storage-0-b"); n.State != models.StateDown {
		t.Errorf("replica: %+v", n)
	}
	if got := <-z.a.terms; got != want {
		t.Errorf("primary was told term %d, want %d", got, want)
	}
	if got := z.store.shard(0); got.Term != want || *got.LastAckTerm != want {
		t.Errorf("saved %+v, want term and lastAckTerm %d", got, want)
	}
}

// 0-b misses the write and 0-a cannot take the new term either: not acknowledged.
func TestPrimaryThatCannotTakeTermFailsWrite(t *testing.T) {
	z := newShardZero(t, false)
	z.b.set(func(f *fakeNode) { f.putStatus = http.StatusInternalServerError })
	z.a.set(func(f *fakeNode) { f.termFails = true })

	if code, _ := z.put(t, keyInShard(t, 0), createBody); code != http.StatusServiceUnavailable {
		t.Errorf("got %d", code)
	}
	if n := node(t, z.c, "storage-0-a"); n.State != models.StateDown {
		t.Errorf("primary: %+v", n)
	}
	if got := shard(z.c, 0).LastAckTerm; got != nil && *got > z.term {
		t.Errorf("lastAckTerm raised to %d for an unacknowledged write", *got)
	}
}

// A SYNCING replica gets every write too. If it misses one it is dropped, but the term stays:
// it held nothing anyone relied on, and its sync starts over when it re-registers.
func TestSyncingReplicaGetsWrites(t *testing.T) {
	z := newShardZero(t, true)
	if code, _ := z.put(t, keyInShard(t, 0), createBody); code != http.StatusOK {
		t.Fatalf("got %d", code)
	}
	if n := len(z.b.received()); n != 1 {
		t.Fatalf("syncing replica got %d writes", n)
	}

	z.b.set(func(f *fakeNode) { f.putStatus = http.StatusInternalServerError })
	if code, _ := z.put(t, keyInShard(t, 0)+"2", createBody); code != http.StatusOK {
		t.Fatalf("got %d", code)
	}
	if s := shard(z.c, 0); s.Term != z.term {
		t.Errorf("term changed to %d", s.Term)
	}
}

// If lastAckTerm cannot be saved, the Coordinator must not say OK.
func TestWriteNotAcknowledgedIfStateCannotBeSaved(t *testing.T) {
	z := newShardZero(t, false)
	z.store.saveErr = errors.New("disk full")

	if code, _ := z.put(t, keyInShard(t, 0), createBody); code != http.StatusServiceUnavailable {
		t.Errorf("got %d", code)
	}
}

func TestDeleteWritesTombstone(t *testing.T) {
	z := newShardZero(t, false)
	key := keyInShard(t, 0)
	z.put(t, key, createBody)

	rec := call(t, z.h, http.MethodDelete, "/internal/data/"+key+"?expectedVersion=1", "")
	if rec.Code != http.StatusOK {
		t.Fatalf("got %d %s", rec.Code, rec.Body)
	}
	var doc struct {
		Version int64
		Deleted bool
	}
	_ = json.Unmarshal(rec.Body.Bytes(), &doc)
	if !doc.Deleted || doc.Version != 2 {
		t.Errorf("got %s", rec.Body)
	}
	if bw := z.b.received(); len(bw) != 2 || bw[1].mode != "replicate" {
		t.Errorf("replica got %+v", bw)
	}

	for _, q := range []string{"", "?expectedVersion=x", "?expectedVersion=0"} {
		if rec := call(t, z.h, http.MethodDelete, "/internal/data/"+key+q, ""); rec.Code != http.StatusBadRequest {
			t.Errorf("%q: got %d", q, rec.Code)
		}
	}
}

// Now that 0-b is ACTIVE, it can serve a read when 0-a cannot.
func TestReadFailsOverToActiveReplica(t *testing.T) {
	z := newShardZero(t, false)
	key := keyInShard(t, 0)
	z.b.store(key, `{"from":"b"}`)
	z.a.set(func(f *fakeNode) { f.readStatus = http.StatusInternalServerError })

	rec := call(t, z.h, http.MethodGet, "/internal/data/"+key, "")
	if rec.Code != http.StatusOK || rec.Body.String() != `{"from":"b"}` {
		t.Errorf("got %d %s", rec.Code, rec.Body)
	}
}

// PENDING replicas never get writes: they may be missing older ones, so a copy of one write
// would make them look more up to date than they are.
func TestPendingNodeGetsNoWrites(t *testing.T) {
	z := newShardZero(t, false)
	c := newFakeNode(t)
	registerAt(t, z.c, "storage-0-c", 0, 0, c)

	if code, _ := z.put(t, keyInShard(t, 0), createBody); code != http.StatusOK {
		t.Fatalf("got %d", code)
	}
	if n := len(c.received()); n != 0 {
		t.Errorf("PENDING node got %d writes", n)
	}
}

// State moves only happen from the expected state (the node may have gone DOWN meanwhile).
func TestSyncStateMovesAreGuarded(t *testing.T) {
	z := newShardZero(t, false)
	if err := z.c.FinishSyncing("storage-0-a", 9); !errors.Is(err, cluster.ErrConflict) {
		t.Errorf("FinishSyncing an ACTIVE node: got %v", err)
	}
	if err := z.c.StartSyncing("ghost"); !errors.Is(err, cluster.ErrConflict) {
		t.Errorf("StartSyncing an unknown node: got %v", err)
	}
}
