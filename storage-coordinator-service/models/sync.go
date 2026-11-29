package models

import "encoding/json"

// Sync-state actions sent to a storage node's POST /internal/admin/sync-state.
const (
	SyncBegin    = "begin"
	SyncComplete = "complete"
)

// SyncStateRequest is the body of a storage node's POST /internal/admin/sync-state.
type SyncStateRequest struct {
	Action string `json:"action"`
	Wipe   bool   `json:"wipe,omitempty"` // begin only: delete everything and copy from scratch
	Term   int64  `json:"term,omitempty"` // complete only: the shard's current term
}

// SyncKey is one line of a keysOnly sync stream.
type SyncKey struct {
	Key     string `json:"key"`
	Version int64  `json:"version"`
}

// RepairWrite is the body of a repair write. A null Doc deletes the record.
type RepairWrite struct {
	Doc             json.RawMessage `json:"doc"`
	ExpectedVersion int64           `json:"expectedVersion"`
}
