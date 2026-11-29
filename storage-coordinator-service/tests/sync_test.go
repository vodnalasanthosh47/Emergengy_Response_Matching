package tests

import (
	"testing"
	"time"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/cluster"
	"storage-coordinator-service/services/data"
)

// syncSetup is shard 0 with primary storage-0-a, and storage-0-b joining as PENDING with the
// given consistentUpTo (nil = no data).
type syncSetup struct {
	clock *fakeClock
	c     *cluster.Cluster
	a, b  *fakeNode
	syncs *data.SyncService
}

func newSyncSetup(t *testing.T) *syncSetup {
	t.Helper()
	s := &syncSetup{clock: newClock(), a: newFakeNode(t), b: newFakeNode(t)}
	s.c = newTestCluster(s.clock)
	registerAt(t, s.c, "storage-0-a", 0, 0, s.a)
	if _, err := s.c.ForceElect(0); err != nil {
		t.Fatal(err)
	}
	s.syncs = data.NewSyncService(s.c, data.NewNodeAPI(testToken), s.clock.Now, 7*24*time.Hour, 30*time.Second)
	return s
}

func (s *syncSetup) joinB(t *testing.T, upTo *time.Time) {
	t.Helper()
	if _, err := s.c.Register(models.RegisterRequest{NodeID: "storage-0-b", ShardID: 0,
		Address: s.b.URL, ConsistentUpTo: upTo}); err != nil {
		t.Fatal(err)
	}
}

// storage-0-b was down for a while; its data is correct up to upTo. The sync starts 30 s
// before that:
//
//	k0: changed on a long before the window          → not sent (b already has it)
//	k1: a has v2, b has v1                           → copied (b gets v2)
//	k2: only a has it                                → copied
//	k3: only b has it (written to b, never to a)     → repaired: deleted from b
//	k4: b changed it in the window, a's copy is old  → repaired: b gets a's copy
func TestSyncCatchesUpNode(t *testing.T) {
	s := newSyncSetup(t)
	upTo := s.clock.Now().Add(-time.Hour)
	k := func(n string) string { return keyInShard(t, 0) + n }

	s.a.storeAt(k("0"), 5, upTo.Add(-time.Hour))
	s.a.storeAt(k("1"), 2, upTo.Add(time.Minute))
	s.a.storeAt(k("2"), 1, upTo.Add(2*time.Minute))
	s.a.storeAt(k("4"), 3, upTo.Add(-2*time.Hour))
	s.b.storeAt(k("1"), 1, upTo.Add(-10*time.Second))
	s.b.storeAt(k("3"), 1, upTo.Add(-5*time.Second))
	s.b.storeAt(k("4"), 4, upTo.Add(-20*time.Second))
	s.joinB(t, &upTo)

	s.syncs.Sync(t.Context(), "storage-0-b")

	want := map[string]int64{k("0"): 0, k("1"): 2, k("2"): 1, k("3"): 0, k("4"): 3}
	for key, v := range want {
		if got := s.b.version(key); got != v {
			t.Errorf("%s on b: version %d, want %d", key[len(key)-1:], got, v)
		}
	}
	if n := node(t, s.c, "storage-0-b"); n.State != models.StateActive || n.Role != models.RoleReplica {
		t.Errorf("b: %+v", n)
	}
	term := shard(s.c, 0).Term
	acts := s.b.actions()
	if len(acts) != 2 || acts[0] != (models.SyncStateRequest{Action: "begin"}) ||
		acts[1] != (models.SyncStateRequest{Action: "complete", Term: term}) {
		t.Errorf("sync-state calls: %+v", acts)
	}
}

// No data, or data older than the tombstone TTL: the primary can no longer say what was
// deleted, so b is wiped and gets everything. There is nothing to repair.
func TestSyncWipesStaleOrEmptyNode(t *testing.T) {
	for name, age := range map[string]time.Duration{"no data": -1, "8 days old": 8 * 24 * time.Hour} {
		t.Run(name, func(t *testing.T) {
			s := newSyncSetup(t)
			key := keyInShard(t, 0)
			s.a.storeAt(key, 7, s.clock.Now().Add(-30*24*time.Hour))
			var upTo *time.Time
			if age > 0 {
				u := s.clock.Now().Add(-age)
				upTo = &u
			}
			s.joinB(t, upTo)

			s.syncs.Sync(t.Context(), "storage-0-b")

			if acts := s.b.actions(); len(acts) == 0 || !acts[0].Wipe {
				t.Errorf("begin was not a wipe: %+v", acts)
			}
			if got := s.b.version(key); got != 7 {
				t.Errorf("old record not copied: version %d", got)
			}
			for _, w := range s.b.received() {
				if w.mode == "repair" {
					t.Errorf("unexpected repair after a wipe: %+v", w)
				}
			}
		})
	}
}

// The primary's stream breaks halfway: the sync must fail (not be taken as complete), and b is
// marked DOWN so it re-registers and starts over.
func TestBrokenStreamFailsSync(t *testing.T) {
	s := newSyncSetup(t)
	for i := range 3 {
		s.a.storeAt(keyInShard(t, 0)+string(rune('a'+i)), 1, s.clock.Now().Add(-time.Duration(i)*time.Minute))
	}
	s.a.set(func(f *fakeNode) { f.streamBreak = true })
	s.joinB(t, nil)

	s.syncs.Sync(t.Context(), "storage-0-b")

	if n := node(t, s.c, "storage-0-b"); n.State != models.StateDown {
		t.Errorf("b: %+v", n)
	}
	for _, a := range s.b.actions() {
		if a.Action == "complete" {
			t.Error("sync was completed despite the broken stream")
		}
	}
}

func TestFailedBeginMarksNodeDown(t *testing.T) {
	s := newSyncSetup(t)
	s.b.set(func(f *fakeNode) { f.syncStatus = 500 })
	s.joinB(t, nil)

	s.syncs.Sync(t.Context(), "storage-0-b")
	if n := node(t, s.c, "storage-0-b"); n.State != models.StateDown {
		t.Errorf("b: %+v", n)
	}
}

// Only PENDING nodes are synced; anything else is left alone.
func TestSyncSkipsNodesThatAreNotPending(t *testing.T) {
	s := newSyncSetup(t)
	s.syncs.Sync(t.Context(), "storage-0-a") // the primary
	s.syncs.Sync(t.Context(), "ghost")
	if acts := s.a.actions(); len(acts) != 0 {
		t.Errorf("primary got sync calls: %+v", acts)
	}
	if n := node(t, s.c, "storage-0-a"); n.State != models.StateActive {
		t.Errorf("primary: %+v", n)
	}
}

// Syncs are requested when a node registers behind a primary and when it loses an election,
// but not while the shard has no primary.
func TestSyncIsRequested(t *testing.T) {
	c := newTestCluster(newClock())
	asked := make(chan string, 5)
	c.OnNeedsSync(func(id string) { asked <- id })
	expect := func(want string) {
		t.Helper()
		select {
		case got := <-asked:
			if got != want {
				t.Errorf("sync requested for %s, want %s", got, want)
			}
		case <-time.After(time.Second):
			t.Errorf("no sync requested for %s", want)
		}
	}

	register(t, c, "storage-0-a", 0, 2)
	register(t, c, "storage-0-b", 0, 1)
	select {
	case id := <-asked:
		t.Fatalf("sync requested for %s with no primary", id)
	case <-time.After(50 * time.Millisecond):
	}

	c.TryCloseElections() // a wins, b lost
	expect("storage-0-b")

	register(t, c, "storage-0-c", 0, 0) // joins behind primary a
	expect("storage-0-c")
}

// The whole path with the real wiring: b registers behind a and ends up ACTIVE on its own.
func TestRegisteredNodeBecomesActive(t *testing.T) {
	s := newSyncSetup(t)
	s.c.OnNeedsSync(func(id string) { s.syncs.Sync(t.Context(), id) })
	s.a.storeAt(keyInShard(t, 0), 1, s.clock.Now())

	s.joinB(t, nil)

	deadline := time.Now().Add(2 * time.Second)
	for node(t, s.c, "storage-0-b").State != models.StateActive {
		if time.Now().After(deadline) {
			t.Fatalf("b never became ACTIVE: %+v", node(t, s.c, "storage-0-b"))
		}
		time.Sleep(10 * time.Millisecond)
	}
}
