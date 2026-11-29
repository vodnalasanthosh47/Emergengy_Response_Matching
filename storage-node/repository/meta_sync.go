package repository

import (
	"context"
	"time"

	"go.mongodb.org/mongo-driver/v2/bson"

	"storage-node/models"
)

// BeginSync marks the node as syncing and records how far its data is known to be correct.
// It only acts if the node is not already syncing: after a crash mid-sync, the older (safe)
// consistentUpTo is kept instead of being replaced by a later, half-synced one.
func (r *MetaRepo) BeginSync(ctx context.Context, consistentUpTo *time.Time) error {
	_, err := r.coll.UpdateOne(ctx,
		bson.M{"_id": models.MetaID, "syncing": false},
		bson.M{"$set": bson.M{"syncing": true, "consistentUpTo": consistentUpTo}})
	return err
}

// BeginWipedSync marks the node as syncing from nothing (its records were just deleted).
func (r *MetaRepo) BeginWipedSync(ctx context.Context) error {
	_, err := r.coll.UpdateOne(ctx,
		bson.M{"_id": models.MetaID},
		bson.M{"$set": bson.M{"syncing": true, "consistentUpTo": nil}})
	return err
}

// CompleteSync clears the syncing flag and adopts the shard's term (never lowering its own).
func (r *MetaRepo) CompleteSync(ctx context.Context, term int64) error {
	_, err := r.coll.UpdateOne(ctx,
		bson.M{"_id": models.MetaID},
		bson.M{"$set": bson.M{"syncing": false, "consistentUpTo": nil}, "$max": bson.M{"term": term}})
	return err
}
