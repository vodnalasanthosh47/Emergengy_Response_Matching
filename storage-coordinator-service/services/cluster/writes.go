package cluster

import (
	"fmt"

	"storage-coordinator-service/models"
)

// WritePlan is who a write goes to, copied out under the lock.
type WritePlan struct {
	Primary  models.Node
	Replicas []models.Node // ACTIVE and SYNCING replicas: every node that must hold the write
	Term     int64         // sent with the write as X-Term
}

// WriteTargets returns the shard's write plan, or ErrUnavailable when it has no primary.
func (c *Cluster) WriteTargets(shardID int) (WritePlan, error) {
	c.mu.Lock()
	defer c.mu.Unlock()

	s := c.shards[shardID]
	p := c.nodes[s.Primary]
	if p == nil {
		return WritePlan{}, ErrUnavailable
	}
	plan := WritePlan{Primary: *p, Term: s.Term}
	for _, n := range c.nodes {
		if n.ShardID == shardID && n.ID != p.ID && (n.State == models.StateActive || n.State == models.StateSyncing) {
			plan.Replicas = append(plan.Replicas, *n)
		}
	}
	return plan, nil
}

// DropNodes marks DOWN the nodes that missed a write (raising the term if any was ACTIVE), then
// returns the shard's term and the nodes that must learn it: the primary and the ACTIVE
// replicas. If primaryID is no longer the primary, the write cannot be acknowledged.
func (c *Cluster) DropNodes(shardID int, primaryID string, failed []string) (int64, []models.Node, error) {
	c.mu.Lock()
	defer c.mu.Unlock()

	for _, id := range failed {
		if n := c.nodes[id]; n != nil {
			c.markDown(n)
		}
	}
	s := c.shards[shardID]
	if s.Primary != primaryID {
		return 0, nil, fmt.Errorf("%w: primary of shard %d changed during a write", ErrUnavailable, shardID)
	}
	survivors := []models.Node{*c.nodes[primaryID]}
	for _, n := range c.nodesIn(shardID, models.StateActive) {
		if n.ID != primaryID {
			survivors = append(survivors, *n)
		}
	}
	return s.Term, survivors, nil
}

// RecordAck notes that a write carrying this term is about to be acknowledged. It is saved to
// disk first: after a Coordinator restart, only a node with at least this term may win an
// election. If the save fails, the write must not be acknowledged.
func (c *Cluster) RecordAck(shardID int, term int64) error {
	c.mu.Lock()
	defer c.mu.Unlock()

	s := c.shards[shardID]
	if s.LastAckTerm != nil && *s.LastAckTerm >= term {
		return nil
	}
	s.LastAckTerm = &term // new pointer, never edited in place: View shares it
	if err := c.persist(); err != nil {
		return fmt.Errorf("%w: could not save lastAckTerm: %v", ErrUnavailable, err)
	}
	return nil
}
