package models

import "time"

// Sync-state actions, sent by the Coordinator to POST /internal/admin/sync-state.
const (
	SyncBegin    = "begin"
	SyncComplete = "complete"
)

// TermRequest is the body of POST /internal/admin/term.
type TermRequest struct {
	Term int64 `json:"term"`
}

// SyncStateRequest is the body of POST /internal/admin/sync-state.
type SyncStateRequest struct {
	Action string `json:"action"` // begin | complete
	Wipe   bool   `json:"wipe"`   // begin only: delete everything and re-copy from scratch
	Term   int64  `json:"term"`   // complete only: the shard's current term
}

// Freshness tells the Coordinator how up to date this node is. It decides elections and
// where a recovery sync starts.
type Freshness struct {
	Term           int64      `json:"term"`
	ConsistentUpTo *time.Time `json:"consistentUpTo"` // nil = no data known correct
}
