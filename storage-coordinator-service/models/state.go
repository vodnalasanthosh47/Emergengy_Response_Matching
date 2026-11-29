package models

// SavedState is what the Coordinator writes to STATE_FILE: only the numbers that cannot be
// rebuilt from re-registrations after a restart. The node map is not saved.
type SavedState struct {
	Shards []SavedShard `json:"shards"`
}

type SavedShard struct {
	ID          int    `json:"shardId"`
	Term        int64  `json:"term"`
	LastAckTerm *int64 `json:"lastAckTerm"`
}
