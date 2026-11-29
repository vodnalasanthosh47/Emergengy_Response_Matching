// Package models holds the Coordinator's in-memory state types and API bodies.
package models

import "time"

type Role string

const (
	RolePrimary Role = "PRIMARY"
	RoleReplica Role = "REPLICA"
)

// State is where a node is in its lifecycle:
//
//	register → PENDING ──(elected)──────────────→ ACTIVE (primary)
//	           PENDING ──(synced from primary)──→ SYNCING → ACTIVE (replica)
//	any state ──(missed heartbeats / failed call)──→ DOWN ──(re-register)──→ PENDING
type State string

const (
	StatePending State = "PENDING" // registered, waiting to be elected or synced; gets no traffic
	StateSyncing State = "SYNCING" // being caught up; receives replicated writes but no reads
	StateActive  State = "ACTIVE"  // up to date; serves reads (and writes, if primary)
	StateDown    State = "DOWN"    // dead or unreachable; gets no traffic
)

// Node is the Coordinator's view of one storage node.
type Node struct {
	ID             string     `json:"nodeId"`
	ShardID        int        `json:"shardId"`
	Address        string     `json:"address"`
	Role           Role       `json:"role"`
	State          State      `json:"state"`
	LastSeen       time.Time  `json:"lastSeen"`
	Term           int64      `json:"term"`           // as last reported by the node
	ConsistentUpTo *time.Time `json:"consistentUpTo"` // as last reported by the node
}
