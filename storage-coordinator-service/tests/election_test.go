package tests

import (
	"errors"
	"testing"
	"time"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/cluster"
)

func ptr(n int64) *int64 { return &n }

// With NODES_PER_SHARD = 2, the election waits for both nodes, then picks the higher term.
func TestElectionWaitsForAllNodes(t *testing.T) {
	c := newTestCluster(newClock())
	register(t, c, "storage-0-b", 0, 3)
	c.TryCloseElections()
	if p := shard(c, 0).Primary; p != "" {
		t.Fatalf("closed with one of two nodes: %q", p)
	}

	register(t, c, "storage-0-a", 0, 4)
	c.TryCloseElections()

	s := shard(c, 0)
	if s.Primary != "storage-0-a" || s.Election != nil {
		t.Fatalf("got %+v", s)
	}
	// Term: highest seen (4), plus one for the new primary. lastAckTerm: the winner's term.
	if s.Term != 5 || s.LastAckTerm == nil || *s.LastAckTerm != 4 {
		t.Errorf("term %d lastAckTerm %v", s.Term, s.LastAckTerm)
	}
	if n := node(t, c, "storage-0-a"); n.Role != models.RolePrimary || n.State != models.StateActive {
		t.Errorf("winner: %+v", n)
	}
	// The loser waits to be synced (step 5).
	if n := node(t, c, "storage-0-b"); n.Role != models.RoleReplica || n.State != models.StatePending {
		t.Errorf("loser: %+v", n)
	}
}

// Same term: the node with the later consistentUpTo wins.
func TestElectionTieBreaksOnConsistentUpTo(t *testing.T) {
	clock := newClock()
	c := newTestCluster(clock)
	older, newer := clock.Now().Add(-time.Hour), clock.Now().Add(-time.Minute)
	_, _ = c.Register(models.RegisterRequest{NodeID: "storage-0-a", ShardID: 0, Address: "a", Term: 2, ConsistentUpTo: &older})
	_, _ = c.Register(models.RegisterRequest{NodeID: "storage-0-b", ShardID: 0, Address: "b", Term: 2, ConsistentUpTo: &newer})

	c.TryCloseElections()
	if p := shard(c, 0).Primary; p != "storage-0-b" {
		t.Errorf("got %q", p)
	}
}

// Only one node comes back: after ELECTION_TIMEOUT (60 s) it is elected alone.
func TestElectionTimesOutWithOneNode(t *testing.T) {
	clock := newClock()
	c := newTestCluster(clock)
	register(t, c, "storage-0-b", 0, 0)

	clock.Advance(59 * time.Second)
	heartbeat(t, c, "storage-0-b", 0)
	c.TryCloseElections()
	if p := shard(c, 0).Primary; p != "" {
		t.Fatalf("closed before the timeout: %q", p)
	}

	clock.Advance(time.Second)
	heartbeat(t, c, "storage-0-b", 0)
	c.TryCloseElections()
	if p := shard(c, 0).Primary; p != "storage-0-b" {
		t.Errorf("got %q", p)
	}
}

// A node that stopped heartbeating is not a candidate, even before the detector marks it DOWN.
func TestElectionIgnoresSilentNodes(t *testing.T) {
	clock := newClock()
	c := newTestCluster(clock)
	register(t, c, "storage-0-a", 0, 0)
	clock.Advance(61 * time.Second)

	c.TryCloseElections()
	if p := shard(c, 0).Primary; p != "" {
		t.Errorf("elected a silent node: %q", p)
	}
}

// The bad-luck scenario, after a Coordinator restart. The saved state says the last
// acknowledged write had term 5. Only storage-0-b (term 4, it missed writes) comes back:
// it must NOT win. When storage-0-a (term 5) returns, it wins.
func TestSavedLastAckTermBlocksStaleNode(t *testing.T) {
	clock := newClock()
	store := &memStore{saved: models.SavedState{Shards: []models.SavedShard{{ID: 0, Term: 6, LastAckTerm: ptr(5)}}}}
	c := newClusterWithStore(clock, store)
	if s := shard(c, 0); s.Term != 6 || *s.LastAckTerm != 5 {
		t.Fatalf("state not restored: %+v", s)
	}

	register(t, c, "storage-0-b", 0, 4)
	clock.Advance(61 * time.Second)
	heartbeat(t, c, "storage-0-b", 4)
	c.TryCloseElections()

	s := shard(c, 0)
	if s.Primary != "" {
		t.Fatalf("stale storage-0-b was elected")
	}
	if s.Election.BlockedOnTerm == nil || *s.Election.BlockedOnTerm != 5 {
		t.Errorf("expected blockedOnTerm 5, got %+v", s.Election)
	}

	register(t, c, "storage-0-a", 0, 5)
	c.TryCloseElections()
	if s := shard(c, 0); s.Primary != "storage-0-a" || s.Term != 7 {
		t.Errorf("got %+v", s)
	}
}

func TestElectionSavesState(t *testing.T) {
	store := &memStore{}
	c := newClusterWithStore(newClock(), store)
	register(t, c, "storage-0-a", 0, 2)
	register(t, c, "storage-0-b", 0, 1)
	c.TryCloseElections()

	saved := store.shard(0)
	if saved.Term != 3 || saved.LastAckTerm == nil || *saved.LastAckTerm != 2 {
		t.Errorf("saved %+v", saved)
	}
}

// The operator accepts possible loss: force-elect picks the freshest live node at once.
func TestForceElect(t *testing.T) {
	clock := newClock()
	store := &memStore{saved: models.SavedState{Shards: []models.SavedShard{{ID: 0, Term: 6, LastAckTerm: ptr(5)}}}}
	c := newClusterWithStore(clock, store)
	register(t, c, "storage-0-b", 0, 4)

	primary, err := c.ForceElect(0)
	if err != nil || primary != "storage-0-b" {
		t.Fatalf("got %q, %v", primary, err)
	}
	// The old lastAckTerm is kept: it still records the last acknowledged write.
	if s := shard(c, 0); s.Primary != "storage-0-b" || s.Election != nil || s.Term != 7 || *s.LastAckTerm != 5 {
		t.Errorf("got %+v", s)
	}
}

func TestForceElectErrors(t *testing.T) {
	c := newTestCluster(newClock())
	if _, err := c.ForceElect(3); !errors.Is(err, cluster.ErrBadRequest) {
		t.Errorf("bad shard: got %v", err)
	}
	if _, err := c.ForceElect(0); !errors.Is(err, cluster.ErrConflict) {
		t.Errorf("no candidates: got %v", err)
	}
	electBoth(t, c, 0)
	if _, err := c.ForceElect(0); !errors.Is(err, cluster.ErrConflict) {
		t.Errorf("shard already has a primary: got %v", err)
	}
}

// Shards are independent: an election on shard 0 does not touch shard 1.
func TestElectionsArePerShard(t *testing.T) {
	c := newTestCluster(newClock())
	electBoth(t, c, 0)
	if s := shard(c, 1); s.Primary != "" || s.Election == nil || s.Term != 0 {
		t.Errorf("shard 1 changed: %+v", s)
	}
}
