// Package cluster holds the Coordinator's in-memory view of every node and shard, and the
// rules that change it (registration, heartbeats, failure detection, elections).
//
// Locking: one mutex guards nodes and shards. Exported methods take the lock; unexported
// helpers assume the caller already holds it (Go mutexes are not reentrant). The lock is never
// held across a network call.
package cluster

import (
	"sort"
	"sync"
	"time"

	"storage-coordinator-service/config"
	"storage-coordinator-service/models"
)

type Cluster struct {
	cfg   config.Config
	now   func() time.Time // injectable clock, so tests can move time forward
	store StateStore

	onPromote   func(address string, term int64) // see OnPromote; nil means do nothing
	onNeedsSync func(nodeID string)              // see OnNeedsSync; nil means do nothing

	mu     sync.Mutex
	nodes  map[string]*models.Node
	shards []*models.Shard
}

// New starts with no nodes and an open election on every shard: after a Coordinator start, no
// primary is known until the nodes report in. Each shard's term and lastAckTerm come back from
// the store, so an election cannot pick a node that missed acknowledged writes.
func New(cfg config.Config, now func() time.Time, store StateStore) (*Cluster, error) {
	saved, err := store.Load()
	if err != nil {
		return nil, err
	}
	c := &Cluster{cfg: cfg, now: now, store: store, nodes: map[string]*models.Node{}}
	for id := range cfg.ShardCount {
		c.shards = append(c.shards, &models.Shard{ID: id})
		c.openElection(id)
	}
	c.restore(saved)
	return c, nil
}

// View returns a copy of the current state, sorted for stable output.
func (c *Cluster) View() models.ClusterView {
	c.mu.Lock()
	defer c.mu.Unlock()

	v := models.ClusterView{Shards: []models.Shard{}, Nodes: []models.Node{}}
	for _, s := range c.shards {
		v.Shards = append(v.Shards, *s)
	}
	for _, n := range c.nodes {
		v.Nodes = append(v.Nodes, *n)
	}
	sort.Slice(v.Nodes, func(i, j int) bool {
		if v.Nodes[i].ShardID != v.Nodes[j].ShardID {
			return v.Nodes[i].ShardID < v.Nodes[j].ShardID
		}
		return v.Nodes[i].ID < v.Nodes[j].ID
	})
	return v
}
