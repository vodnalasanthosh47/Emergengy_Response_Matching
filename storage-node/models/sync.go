package models

// SyncKey is one line of a keysOnly sync stream: enough for the Coordinator to compare versions.
type SyncKey struct {
	Key     string `json:"key"`
	Version int64  `json:"version"`
}
