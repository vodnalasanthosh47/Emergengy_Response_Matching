package cluster

import (
	"fmt"
	"log"

	"storage-coordinator-service/models"
)

// TryCloseElections tries to close every open election. Runs every second.
func (c *Cluster) TryCloseElections() {
	c.mu.Lock()
	defer c.mu.Unlock()

	for _, s := range c.shards {
		if s.Election != nil {
			c.tryClose(s)
		}
	}
}

// ForceElect is the operator's escape hatch for a shard stuck waiting for an up-to-date node:
// it elects the freshest live PENDING node now, accepting that acknowledged writes may be lost.
func (c *Cluster) ForceElect(shardID int) (string, error) {
	if shardID < 0 || shardID >= c.cfg.ShardCount {
		return "", fmt.Errorf("%w: shardId must be 0..%d", ErrBadRequest, c.cfg.ShardCount-1)
	}
	c.mu.Lock()
	defer c.mu.Unlock()

	s := c.shards[shardID]
	if s.Election == nil {
		return "", fmt.Errorf("%w: shard %d already has primary %s", ErrConflict, shardID, s.Primary)
	}
	cands := c.candidates(shardID)
	if len(cands) == 0 {
		return "", fmt.Errorf("%w: shard %d has no live PENDING node", ErrConflict, shardID)
	}
	p := best(cands)
	log.Printf("WARN: forced election on shard %d: acknowledged writes may be lost", shardID)
	c.closeWith(s, p, cands)
	return p.ID, nil
}

// openElection clears the shard's primary and starts waiting for its nodes. Caller holds mu.
func (c *Cluster) openElection(shardID int) {
	s := c.shards[shardID]
	s.Primary = ""
	s.Election = &models.Election{OpenedAt: c.now()}
}

// tryClose closes the election once every node is back, or once ELECTION_TIMEOUT has passed
// with at least one. Only a node whose term reaches the required term may win: a lower term
// proves it missed acknowledged writes. Caller holds mu.
func (c *Cluster) tryClose(s *models.Shard) {
	cands := c.candidates(s.ID)
	if len(cands) == 0 {
		return
	}
	allIn := len(cands) >= c.cfg.NodesPerShard
	timedOut := c.now().Sub(s.Election.OpenedAt) >= c.cfg.ElectionTimeout
	if !allIn && !timedOut {
		return
	}

	required := requiredTerm(s, cands)
	var eligible []*models.Node
	for _, n := range cands {
		if n.Term >= required {
			eligible = append(eligible, n)
		}
	}
	if len(eligible) == 0 {
		c.markBlocked(s, required)
		return // the shard keeps answering 503 until an up-to-date node returns or force-elect
	}
	c.closeWith(s, best(eligible), cands)
}

// requiredTerm is the shard's lastAckTerm. If no write has been acknowledged since the shard
// state was first created, the best we can do is the highest term among the candidates.
func requiredTerm(s *models.Shard, cands []*models.Node) int64 {
	if s.LastAckTerm != nil {
		return *s.LastAckTerm
	}
	var max int64
	for _, n := range cands {
		if n.Term > max {
			max = n.Term
		}
	}
	return max
}

// markBlocked records (and logs once) that the election is waiting for a node with this term.
// The Election is replaced, not edited, because View hands out copies that share the pointer.
func (c *Cluster) markBlocked(s *models.Shard, required int64) {
	if b := s.Election.BlockedOnTerm; b != nil && *b == required {
		return
	}
	log.Printf("CRITICAL: shard %d is waiting for a node with term >= %d (force-elect to override)", s.ID, required)
	s.Election = &models.Election{OpenedAt: s.Election.OpenedAt, BlockedOnTerm: &required}
}

// closeWith ends the election with p as primary. Caller holds mu.
func (c *Cluster) closeWith(s *models.Shard, p *models.Node, cands []*models.Node) {
	s.Election = nil
	for _, n := range cands {
		s.Term = max(s.Term, n.Term) // never hand out a term a node has already seen
	}
	c.promote(p)
	if s.LastAckTerm == nil {
		t := p.Term
		s.LastAckTerm = &t
	}
	_ = c.persist() // a failure is logged; the next write persists again before it is acknowledged
	for _, n := range cands {
		if n.ID != p.ID {
			c.requestSync(n.ID) // the losers catch up from the new primary
		}
	}
}

// candidates are the shard's PENDING nodes that heartbeated recently. Caller holds mu.
func (c *Cluster) candidates(shardID int) []*models.Node {
	cutoff := c.now().Add(-c.cfg.DownAfter())
	var out []*models.Node
	for _, n := range c.nodesIn(shardID, models.StatePending) {
		if !n.LastSeen.Before(cutoff) {
			out = append(out, n)
		}
	}
	return out
}
