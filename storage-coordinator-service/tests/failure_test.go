package tests

import (
	"errors"
	"testing"
	"time"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/cluster"
)

// electBoth registers storage-0-a (term aTerm) and storage-0-b (term 0) and closes the election.
func electBoth(t *testing.T, c *cluster.Cluster, aTerm int64) {
	t.Helper()
	register(t, c, "storage-0-a", 0, aTerm)
	register(t, c, "storage-0-b", 0, 0)
	c.TryCloseElections()
	if p := shard(c, 0).Primary; p != "storage-0-a" {
		t.Fatalf("expected storage-0-a to be elected, got %q", p)
	}
}

// DownAfter is 6 s: silence of exactly 6 s is still alive, anything more is DOWN.
func TestSilentNodeIsMarkedDown(t *testing.T) {
	clock := newClock()
	c := newTestCluster(clock)
	register(t, c, "storage-0-a", 0, 0)

	clock.Advance(6 * time.Second)
	c.CheckHeartbeats()
	if s := node(t, c, "storage-0-a").State; s != models.StatePending {
		t.Fatalf("6 s of silence: got %s", s)
	}

	clock.Advance(time.Second)
	c.CheckHeartbeats()
	if s := node(t, c, "storage-0-a").State; s != models.StateDown {
		t.Fatalf("7 s of silence: got %s", s)
	}
	// A DOWN node must register again.
	if _, err := c.Heartbeat(models.HeartbeatRequest{NodeID: "storage-0-a"}); !errors.Is(err, cluster.ErrUnknownNode) {
		t.Errorf("heartbeat after DOWN: got %v", err)
	}
}

func TestHeartbeatsKeepNodeAlive(t *testing.T) {
	clock := newClock()
	c := newTestCluster(clock)
	register(t, c, "storage-0-a", 0, 0)

	for range 10 {
		clock.Advance(2 * time.Second)
		heartbeat(t, c, "storage-0-a", 0)
		c.CheckHeartbeats()
	}
	if s := node(t, c, "storage-0-a").State; s != models.StatePending {
		t.Errorf("got %s", s)
	}
}

// A PENDING node held no writes anyone relies on, so losing it does not change the term.
func TestPendingNodeDownKeepsTerm(t *testing.T) {
	clock := newClock()
	store := &memStore{}
	c := newClusterWithStore(clock, store)
	register(t, c, "storage-0-b", 0, 0)

	clock.Advance(7 * time.Second)
	c.CheckHeartbeats()
	if term := shard(c, 0).Term; term != 0 {
		t.Errorf("term changed to %d", term)
	}
	if store.saves != 0 {
		t.Errorf("nothing changed, yet state was saved %d times", store.saves)
	}
}

// Primary storage-0-a dies and there is no ACTIVE replica: the term goes up, an election opens
// and the shard has no primary (it answers 503) until the election closes.
func TestPrimaryDownOpensElection(t *testing.T) {
	clock := newClock()
	store := &memStore{}
	c := newClusterWithStore(clock, store)
	electBoth(t, c, 0)
	termBefore := shard(c, 0).Term

	clock.Advance(7 * time.Second)
	heartbeat(t, c, "storage-0-b", 0) // only b is still alive
	c.CheckHeartbeats()

	s := shard(c, 0)
	if s.Primary != "" || s.Election == nil {
		t.Fatalf("expected an open election, got %+v", s)
	}
	if s.Term != termBefore+1 {
		t.Errorf("term: got %d, want %d", s.Term, termBefore+1)
	}
	if store.shard(0).Term != s.Term {
		t.Errorf("term not saved: saved %d, in memory %d", store.shard(0).Term, s.Term)
	}
	if n := node(t, c, "storage-0-a"); n.State != models.StateDown || n.Role != models.RoleReplica {
		t.Errorf("old primary: %+v", n)
	}
}

// storage-0-a restarts so fast the detector never notices. Registering again must still count
// as a failure: it may have missed writes, so it must not stay primary.
func TestRestartedPrimaryLosesPrimacy(t *testing.T) {
	clock := newClock()
	c := newTestCluster(clock)
	electBoth(t, c, 0)
	termBefore := shard(c, 0).Term

	register(t, c, "storage-0-a", 0, 0)

	s := shard(c, 0)
	if s.Primary != "" || s.Election == nil || s.Term != termBefore+1 {
		t.Errorf("got %+v", s)
	}
	if n := node(t, c, "storage-0-a"); n.State != models.StatePending || n.Role != models.RoleReplica {
		t.Errorf("restarted node: %+v", n)
	}
}
