package models

// WriteRequest is the body of PUT /internal/data/{key}. ExpectedVersion 0 means "create";
// otherwise the write only lands if the record is still at that version (else 409).
type WriteRequest struct {
	Value           map[string]any `json:"value"`
	Indexes         map[string]any `json:"indexes"`
	ExpectedVersion int64          `json:"expectedVersion"`
	Deleted         bool           `json:"deleted,omitempty"` // set by DELETE: a tombstone write
}
