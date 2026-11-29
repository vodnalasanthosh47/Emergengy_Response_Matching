package models

import "encoding/json"

// QueryRequest is the body of POST /internal/query, passed to each shard unchanged.
// Filter keys are "indexes.<field>" or "updatedAt"; see the storage node for the operators.
// Limit applies per shard.
type QueryRequest struct {
	Filter map[string]any `json:"filter"`
	Limit  int64          `json:"limit"`
}

// QueryResponse is the combined answer of every shard asked.
type QueryResponse struct {
	Docs      []json.RawMessage `json:"docs"`
	Partial   bool              `json:"partial"`   // a shard could not answer: docs may be missing
	Truncated bool              `json:"truncated"` // a shard hit the limit: there may be more
}
