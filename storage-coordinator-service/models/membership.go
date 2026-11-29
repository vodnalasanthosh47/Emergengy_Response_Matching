package models

import "time"

// RegisterRequest is the body of POST /internal/nodes/register.
type RegisterRequest struct {
	NodeID         string     `json:"nodeId"`
	ShardID        int        `json:"shardId"`
	Address        string     `json:"address"`
	Term           int64      `json:"term"`
	ConsistentUpTo *time.Time `json:"consistentUpTo"`
}

// HeartbeatRequest is the body of POST /internal/nodes/heartbeat.
type HeartbeatRequest struct {
	NodeID         string     `json:"nodeId"`
	Term           int64      `json:"term"`
	ConsistentUpTo *time.Time `json:"consistentUpTo"`
}

// MembershipResponse tells a node what the Coordinator currently thinks of it.
type MembershipResponse struct {
	Role  Role  `json:"role"`
	State State `json:"state"`
}

// ClusterView is the body of GET /internal/cluster (for operators and demos).
type ClusterView struct {
	Shards []Shard `json:"shards"`
	Nodes  []Node  `json:"nodes"`
}
