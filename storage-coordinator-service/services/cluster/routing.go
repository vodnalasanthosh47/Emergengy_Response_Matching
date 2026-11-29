package cluster

import (
	"sort"

	"storage-coordinator-service/models"
)

// ReadTargets lists the nodes that may serve a read for the shard: the primary first, then
// ACTIVE replicas (freshest first). PENDING, SYNCING and DOWN nodes may be missing writes, so
// they never serve reads. Returns copies, so the caller can make network calls without the lock.
func (c *Cluster) ReadTargets(shardID int) []models.Node {
	c.mu.Lock()
	defer c.mu.Unlock()

	var out []models.Node
	s := c.shards[shardID]
	if p := c.nodes[s.Primary]; p != nil {
		out = append(out, *p)
	}
	replicas := []*models.Node{}
	for _, n := range c.nodesIn(shardID, models.StateActive) {
		if n.ID != s.Primary {
			replicas = append(replicas, n)
		}
	}
	sort.Slice(replicas, func(i, j int) bool { return fresher(replicas[i], replicas[j]) })
	for _, n := range replicas {
		out = append(out, *n)
	}
	return out
}

// MarkDown takes a node out of service at once, without waiting for missed heartbeats: used
// when a call to it fails. If the node has meanwhile restarted and re-registered, this marks the
// new registration DOWN instead; that is harmless, as its next heartbeat gets a 404 and it
// registers again.
func (c *Cluster) MarkDown(nodeID string) {
	c.mu.Lock()
	defer c.mu.Unlock()

	if n := c.nodes[nodeID]; n != nil {
		c.markDown(n)
	}
}

// OnPromote sets a function called (in its own goroutine) whenever a node becomes primary, with
// its address and the shard's new term. main uses it to push the term to the node. Call it
// before Run.
func (c *Cluster) OnPromote(fn func(address string, term int64)) {
	c.mu.Lock()
	defer c.mu.Unlock()
	c.onPromote = fn
}
