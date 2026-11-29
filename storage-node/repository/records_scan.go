package repository

import (
	"context"
	"errors"
	"time"

	"go.mongodb.org/mongo-driver/v2/bson"
	"go.mongodb.org/mongo-driver/v2/mongo"
	"go.mongodb.org/mongo-driver/v2/mongo/options"

	"storage-node/models"
)

// Find returns up to limit live (non-deleted) records matching filter.
func (r *RecordsRepo) Find(ctx context.Context, filter bson.M, limit int64) ([]models.Record, error) {
	filter["deleted"] = bson.M{"$ne": true}
	cur, err := r.coll.Find(ctx, filter, options.Find().SetLimit(limit))
	if err != nil {
		return nil, err
	}
	recs := []models.Record{}
	err = cur.All(ctx, &recs)
	return recs, err
}

// ScanSince calls fn for every record changed at or after since, oldest first, tombstones
// included. Records are read one at a time, so a whole shard never sits in memory.
func (r *RecordsRepo) ScanSince(ctx context.Context, since time.Time, fn func(models.Record) error) error {
	cur, err := r.coll.Find(ctx,
		bson.M{"updatedAt": bson.M{"$gte": since}},
		options.Find().SetSort(bson.D{{Key: "updatedAt", Value: 1}}))
	if err != nil {
		return err
	}
	defer cur.Close(ctx)

	for cur.Next(ctx) {
		var rec models.Record
		if err := cur.Decode(&rec); err != nil {
			return err
		}
		if err := fn(rec); err != nil {
			return err
		}
	}
	return cur.Err()
}

// MaxUpdatedAt returns the newest updatedAt on this node, or nil if it holds no records.
func (r *RecordsRepo) MaxUpdatedAt(ctx context.Context) (*time.Time, error) {
	var rec models.Record
	err := r.coll.FindOne(ctx, bson.M{},
		options.FindOne().SetSort(bson.D{{Key: "updatedAt", Value: -1}})).Decode(&rec)
	if errors.Is(err, mongo.ErrNoDocuments) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	return &rec.UpdatedAt, nil
}

// DeleteAll empties the node before a full re-copy.
func (r *RecordsRepo) DeleteAll(ctx context.Context) error {
	_, err := r.coll.DeleteMany(ctx, bson.M{})
	return err
}

// PurgeTombstones permanently removes records deleted before cutoff.
func (r *RecordsRepo) PurgeTombstones(ctx context.Context, cutoff time.Time) (int64, error) {
	res, err := r.coll.DeleteMany(ctx, bson.M{"deleted": true, "updatedAt": bson.M{"$lt": cutoff}})
	if err != nil {
		return 0, err
	}
	return res.DeletedCount, nil
}
