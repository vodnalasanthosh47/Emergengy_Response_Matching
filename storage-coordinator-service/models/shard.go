package models

import "time"

// Shard is the Coordinator's view of one shard.
type Shard struct {
	ID      int    `json:"shardId"`
	Primary string `json:"primary"` // node ID, "" when there is none
	// Term goes up whenever the shard's set of up-to-date nodes shrinks or a primary changes.
	// Every write carries it, so a node that missed writes has a lower term.
	Term int64 `json:"term"`
	// LastAckTerm is the term of the last acknowledged write: only nodes with at least this term
	// can hold every acknowledged write. nil until the first write after a Coordinator start.
	LastAckTerm *int64    `json:"lastAckTerm"`
	Election    *Election `json:"election"` // nil when no election is open
}

// Election is open while a shard has no primary and waits for its nodes to report in.
type Election struct {
	OpenedAt time.Time `json:"openedAt"`
	// BlockedOnTerm is set when every live node is behind: no one has this term yet.
	BlockedOnTerm *int64 `json:"blockedOnTerm,omitempty"`
}
