package models

import "time"

// MetaID is the _id of the single document in the _meta collection.
const MetaID = "node"

// Meta is the node's own state, kept in the _meta collection so it survives restarts.
type Meta struct {
	ID             string     `bson:"_id"`
	Term           int64      `bson:"term"`           // highest shard term this node has seen
	Syncing        bool       `bson:"syncing"`        // true while a recovery sync is running
	ConsistentUpTo *time.Time `bson:"consistentUpTo"` // data known correct up to here (set while syncing)
}
