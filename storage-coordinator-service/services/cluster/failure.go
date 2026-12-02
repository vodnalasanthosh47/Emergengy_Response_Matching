package cluster

import (
	"log"

	"storage-coordinator-service/models"
)

// CheckHeartbeats marks DOWN every node that has been silent longer than DownAfter
// (3 missed heartbeats = 6 s). Runs every HeartbeatInterval.
func (c *Cluster) CheckHeartbeats() {
	c.mu.Lock()
	defer c.mu.Unlock()

	cutoff := c.now().Add(-c.cfg.DownAfter())
	for _, n := range c.nodes {
		if n.State != models.StateDown && n.LastSeen.Before(cutoff) {
			log.Printf("node %s (shard %d) missed heartbeats", n.ID, n.ShardID)
			c.markDown(n)
		}
	}
}

// markDown takes a node out of service. Caller holds mu.
//
//   - If it was ACTIVE, the shard's term goes up: writes acknowledged from now on carry a term
//     this node never saw, so if it comes back it can prove it is behind.
//   - If it was the primary, an ACTIVE replica (which holds every acknowledged write) takes
//     over at once. With none, an election opens and the shard answers 503 until it closes.
func (c *Cluster) markDown(n *models.Node) {
	if n.State == models.StateDown {
		return
	}
	wasActive := n.State == models.StateActive
	n.State = models.StateDown
	log.Printf("node %s (shard %d) is DOWN", n.ID, n.ShardID)

	s := c.shards[n.ShardID]
	if !wasActive {
		return // PENDING or SYNCING: it held no writes anyone relies on
	}
	s.Term++
	if s.Primary == n.ID {
		n.Role = models.RoleReplica
		s.Primary = ""
		if r := best(c.nodesIn(n.ShardID, models.StateActive)); r != nil {
			c.promote(r)
		} else {
			c.openElection(n.ShardID)
		}
	}
	_ = c.persist() // a failure is logged; the next write persists again before it is acknowledged
}

// promote makes p the shard's primary and raises the term. Caller holds mu and persists.
func (c *Cluster) promote(p *models.Node) {
	s := c.shards[p.ShardID]
	p.Role = models.RolePrimary
	p.State = models.StateActive
	s.Primary = p.ID
	s.Term++
	log.Printf("node %s is now PRIMARY of shard %d (term %d)", p.ID, s.ID, s.Term)
	if c.onPromote != nil {
		go c.onPromote(p.Address, s.Term) // a network call: never under the lock
	}
}

// nodesIn lists the shard's nodes in the given state. Caller holds mu.
func (c *Cluster) nodesIn(shardID int, state models.State) []*models.Node {
	var out []*models.Node
	for _, n := range c.nodes {
		if n.ShardID == shardID && n.State == state {
			out = append(out, n)
		}
	}
	return out
}

// best picks the most up-to-date node: highest term, then latest consistentUpTo, then smallest
// ID (so the choice never depends on map order). Returns nil for an empty list.
func best(nodes []*models.Node) *models.Node {
	var b *models.Node
	for _, n := range nodes {
		if b == nil || fresher(n, b) {
			b = n
		}
	}
	return b
}

func fresher(a, b *models.Node) bool {
	if a.Term != b.Term {
		return a.Term > b.Term
	}
	switch {
	case a.ConsistentUpTo == nil && b.ConsistentUpTo == nil:
		return a.ID < b.ID
	case b.ConsistentUpTo == nil:
		return true
	case a.ConsistentUpTo == nil:
		return false
	case !a.ConsistentUpTo.Equal(*b.ConsistentUpTo):
		return a.ConsistentUpTo.After(*b.ConsistentUpTo)
	}
	return a.ID < b.ID
}
