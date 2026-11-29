// Package models holds the data types stored on and exchanged with a storage node.
package models

import "time"

// Record is the wrapper every stored entity lives in. The node never looks inside Value;
// it only filters on Indexes.
type Record struct {
	Key       string         `bson:"_id"       json:"key"`
	Value     map[string]any `bson:"value"     json:"value"`
	Indexes   map[string]any `bson:"indexes"   json:"indexes"` // scalar fields used by queries
	Version   int64          `bson:"version"   json:"version"` // +1 on every successful write
	UpdatedAt time.Time      `bson:"updatedAt" json:"updatedAt"`
	Deleted   bool           `bson:"deleted"   json:"deleted"` // tombstone, purged after TombstoneTTL
}
