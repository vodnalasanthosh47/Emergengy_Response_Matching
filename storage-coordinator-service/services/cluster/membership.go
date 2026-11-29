package cluster

import (
	"fmt"

	"storage-coordinator-service/models"
)

// Register records a node that has just started (or restarted). It always joins as a PENDING
// replica: it gets no traffic until an election picks it or a recovery sync catches it up.
func (c *Cluster) Register(req models.RegisterRequest) (models.MembershipResponse, error) {
	if err := c.validateRegister(req); err != nil {
		return models.MembershipResponse{}, err
	}

	c.mu.Lock()
	defer c.mu.Unlock()

	// A node registering again restarted before the detector noticed. It may have missed writes
	// while it was gone, so first treat it as failed (if it was primary, a replica takes over).
	if old := c.nodes[req.NodeID]; old != nil {
		c.markDown(old)
	}
	c.nodes[req.NodeID] = &models.Node{
		ID:             req.NodeID,
		ShardID:        req.ShardID,
		Address:        req.Address,
		Role:           models.RoleReplica,
		State:          models.StatePending,
		LastSeen:       c.now(),
		Term:           req.Term,
		ConsistentUpTo: req.ConsistentUpTo,
	}
	s := c.shards[req.ShardID]
	if s.Primary == "" {
		if s.Election == nil {
			c.openElection(req.ShardID)
		}
	} else {
		c.requestSync(req.NodeID) // catch it up from the primary
	}
	return models.MembershipResponse{Role: models.RoleReplica, State: models.StatePending}, nil
}

// Heartbeat refreshes a live node's freshness. An unknown or DOWN node gets ErrUnknownNode,
// which tells it to register again (and so be re-synced).
func (c *Cluster) Heartbeat(req models.HeartbeatRequest) (models.MembershipResponse, error) {
	c.mu.Lock()
	defer c.mu.Unlock()

	n := c.nodes[req.NodeID]
	if n == nil || n.State == models.StateDown {
		return models.MembershipResponse{}, ErrUnknownNode
	}
	n.LastSeen = c.now()
	n.Term = req.Term
	n.ConsistentUpTo = req.ConsistentUpTo
	return models.MembershipResponse{Role: n.Role, State: n.State}, nil
}

func (c *Cluster) validateRegister(req models.RegisterRequest) error {
	switch {
	case req.NodeID == "":
		return fmt.Errorf("%w: nodeId is required", ErrBadRequest)
	case req.Address == "":
		return fmt.Errorf("%w: address is required", ErrBadRequest)
	case req.ShardID < 0 || req.ShardID >= c.cfg.ShardCount:
		return fmt.Errorf("%w: shardId must be 0..%d", ErrBadRequest, c.cfg.ShardCount-1)
	}
	return nil
}
