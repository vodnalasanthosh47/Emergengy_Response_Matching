package cluster

import (
	"fmt"

	"storage-coordinator-service/models"
)

// StartSyncing moves a PENDING node to SYNCING: from now on it receives every replicated write
// (but still serves no reads) while recovery sync copies what it missed. Used by step 5.
func (c *Cluster) StartSyncing(nodeID string) error {
	return c.moveState(nodeID, models.StatePending, models.StateSyncing, 0)
}

// FinishSyncing moves a SYNCING node to ACTIVE once it holds every write up to term: it can now
// serve reads and take over as primary.
func (c *Cluster) FinishSyncing(nodeID string, term int64) error {
	return c.moveState(nodeID, models.StateSyncing, models.StateActive, term)
}

// moveState changes a node's state only if it is still in the expected one: the node may have
// been marked DOWN (or re-registered) while the caller was busy over the network.
func (c *Cluster) moveState(nodeID string, from, to models.State, term int64) error {
	c.mu.Lock()
	defer c.mu.Unlock()

	n := c.nodes[nodeID]
	if n == nil || n.State != from {
		return fmt.Errorf("%w: node %s is not %s", ErrConflict, nodeID, from)
	}
	n.State = to
	if term > n.Term {
		n.Term = term
	}
	return nil
}

// SyncPlan is what a recovery sync needs, copied out under the lock.
type SyncPlan struct {
	Node    models.Node // the PENDING node to catch up
	Primary models.Node // where the data comes from
}

// SyncPlanFor returns the plan for catching up a PENDING node. ErrConflict if the node is not
// PENDING (already syncing, DOWN, gone); ErrUnavailable if its shard has no primary, in which
// case the election decides what happens to it.
func (c *Cluster) SyncPlanFor(nodeID string) (SyncPlan, error) {
	c.mu.Lock()
	defer c.mu.Unlock()

	n := c.nodes[nodeID]
	if n == nil || n.State != models.StatePending {
		return SyncPlan{}, fmt.Errorf("%w: node %s is not PENDING", ErrConflict, nodeID)
	}
	p := c.nodes[c.shards[n.ShardID].Primary]
	if p == nil {
		return SyncPlan{}, fmt.Errorf("%w: shard %d has no primary", ErrUnavailable, n.ShardID)
	}
	return SyncPlan{Node: *n, Primary: *p}, nil
}

// Term returns the shard's current term.
func (c *Cluster) Term(shardID int) int64 {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.shards[shardID].Term
}

// OnNeedsSync sets a function called (in its own goroutine) whenever a PENDING node can be
// caught up from a primary. main uses it to run the recovery sync. Call it before Run.
func (c *Cluster) OnNeedsSync(fn func(nodeID string)) {
	c.mu.Lock()
	defer c.mu.Unlock()
	c.onNeedsSync = fn
}

// requestSync asks for a node to be synced. Caller holds mu.
func (c *Cluster) requestSync(nodeID string) {
	if c.onNeedsSync != nil {
		go c.onNeedsSync(nodeID)
	}
}
