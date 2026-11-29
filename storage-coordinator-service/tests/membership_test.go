package tests

import (
	"errors"
	"strings"
	"testing"
	"time"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/cluster"
)

func TestStartsWithOpenElectionOnEveryShard(t *testing.T) {
	v := newTestCluster(newClock()).View()
	if len(v.Shards) != 3 {
		t.Fatalf("got %d shards", len(v.Shards))
	}
	for _, s := range v.Shards {
		if s.Primary != "" || s.Election == nil || s.Term != 0 || s.LastAckTerm != nil {
			t.Errorf("shard %d: %+v", s.ID, s)
		}
	}
}

func TestRegisterJoinsAsPendingReplica(t *testing.T) {
	clock := newClock()
	c := newTestCluster(clock)
	upTo := clock.Now().Add(-time.Minute)

	resp, err := c.Register(models.RegisterRequest{NodeID: "s0-a", ShardID: 0, Address: "http://s0-a:8081",
		Term: 4, ConsistentUpTo: &upTo})
	if err != nil {
		t.Fatal(err)
	}
	if resp.Role != models.RoleReplica || resp.State != models.StatePending {
		t.Errorf("got %+v", resp)
	}
	n := c.View().Nodes[0]
	if n.ID != "s0-a" || n.Term != 4 || !n.ConsistentUpTo.Equal(upTo) || !n.LastSeen.Equal(clock.Now()) {
		t.Errorf("node not recorded correctly: %+v", n)
	}
}

func TestRegisterValidates(t *testing.T) {
	c := newTestCluster(newClock())
	cases := map[string]models.RegisterRequest{
		"no nodeId":      {ShardID: 0, Address: "a"},
		"no address":     {NodeID: "n", ShardID: 0},
		"shard too high": {NodeID: "n", ShardID: 3, Address: "a"},
		"negative shard": {NodeID: "n", ShardID: -1, Address: "a"},
	}
	for name, req := range cases {
		if _, err := c.Register(req); !errors.Is(err, cluster.ErrBadRequest) {
			t.Errorf("%s: got %v", name, err)
		}
	}
	if n := len(c.View().Nodes); n != 0 {
		t.Errorf("invalid registrations must not be stored, got %d nodes", n)
	}
}

// A node that registers again (it restarted) is reset to PENDING with its new freshness.
func TestReRegisterResetsNode(t *testing.T) {
	clock := newClock()
	c := newTestCluster(clock)
	_, _ = c.Register(models.RegisterRequest{NodeID: "n", ShardID: 1, Address: "old", Term: 1})
	clock.Advance(time.Minute)
	_, _ = c.Register(models.RegisterRequest{NodeID: "n", ShardID: 1, Address: "new", Term: 2})

	v := c.View()
	if len(v.Nodes) != 1 {
		t.Fatalf("expected one node, got %d", len(v.Nodes))
	}
	if n := v.Nodes[0]; n.Address != "new" || n.Term != 2 || !n.LastSeen.Equal(clock.Now()) {
		t.Errorf("got %+v", n)
	}
}

func TestHeartbeatUpdatesFreshness(t *testing.T) {
	clock := newClock()
	c := newTestCluster(clock)
	_, _ = c.Register(models.RegisterRequest{NodeID: "n", ShardID: 2, Address: "a", Term: 1})

	clock.Advance(2 * time.Second)
	upTo := clock.Now()
	resp, err := c.Heartbeat(models.HeartbeatRequest{NodeID: "n", Term: 5, ConsistentUpTo: &upTo})
	if err != nil {
		t.Fatal(err)
	}
	if resp.State != models.StatePending {
		t.Errorf("got %+v", resp)
	}
	n := c.View().Nodes[0]
	if n.Term != 5 || !n.ConsistentUpTo.Equal(upTo) || !n.LastSeen.Equal(clock.Now()) {
		t.Errorf("got %+v", n)
	}
}

func TestHeartbeatFromUnknownNode(t *testing.T) {
	c := newTestCluster(newClock())
	if _, err := c.Heartbeat(models.HeartbeatRequest{NodeID: "ghost"}); !errors.Is(err, cluster.ErrUnknownNode) {
		t.Errorf("got %v", err)
	}
}

// View must return copies: changing them must not change the Coordinator's state.
func TestViewReturnsCopies(t *testing.T) {
	c := newTestCluster(newClock())
	_, _ = c.Register(models.RegisterRequest{NodeID: "n", ShardID: 0, Address: "a"})

	v := c.View()
	v.Nodes[0].State = models.StateActive
	v.Shards[0].Primary = "n"

	again := c.View()
	if again.Nodes[0].State != models.StatePending || again.Shards[0].Primary != "" {
		t.Error("View leaked internal state")
	}
}

func TestViewSortsNodesByShardThenID(t *testing.T) {
	c := newTestCluster(newClock())
	for _, r := range []models.RegisterRequest{
		{NodeID: "b", ShardID: 1, Address: "x"}, {NodeID: "a", ShardID: 1, Address: "x"},
		{NodeID: "z", ShardID: 0, Address: "x"},
	} {
		_, _ = c.Register(r)
	}
	var got []string
	for _, n := range c.View().Nodes {
		got = append(got, n.ID)
	}
	if want := "z a b"; strings.Join(got, " ") != want {
		t.Errorf("got %v, want %s", got, want)
	}
}
