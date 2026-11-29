package repository

import (
	"context"

	"go.mongodb.org/mongo-driver/v2/bson"
	"go.mongodb.org/mongo-driver/v2/mongo"
	"go.mongodb.org/mongo-driver/v2/mongo/options"

	"storage-node/models"
)

type RecordsRepo struct {
	coll *mongo.Collection
}

func NewRecordsRepo(db *mongo.Database) *RecordsRepo {
	return &RecordsRepo{coll: db.Collection(recordsColl)}
}

// Get returns the record with key, or mongo.ErrNoDocuments.
func (r *RecordsRepo) Get(ctx context.Context, key string) (models.Record, error) {
	var rec models.Record
	err := r.coll.FindOne(ctx, bson.M{"_id": key}).Decode(&rec)
	return rec, err
}

// Insert creates a new record. Fails with a duplicate-key error if the key exists.
func (r *RecordsRepo) Insert(ctx context.Context, rec models.Record) error {
	_, err := r.coll.InsertOne(ctx, rec)
	return err
}

// UpdateIf applies set and bumps the version, but only if the stored record matches filter.
// Returns the new record, or mongo.ErrNoDocuments when nothing matched.
func (r *RecordsRepo) UpdateIf(ctx context.Context, filter, set bson.M) (models.Record, error) {
	var rec models.Record
	err := r.coll.FindOneAndUpdate(ctx, filter,
		bson.M{"$set": set, "$inc": bson.M{"version": 1}},
		options.FindOneAndUpdate().SetReturnDocument(options.After),
	).Decode(&rec)
	return rec, err
}

// ReplaceIfNotNewer stores rec unless the stored copy has a higher version.
// Using $lte (not $lt) lets the primary's copy overwrite a same-version divergent copy.
func (r *RecordsRepo) ReplaceIfNotNewer(ctx context.Context, rec models.Record) error {
	_, err := r.coll.ReplaceOne(ctx,
		bson.M{"_id": rec.Key, "version": bson.M{"$lte": rec.Version}},
		rec, options.Replace().SetUpsert(true))
	if mongo.IsDuplicateKeyError(err) {
		return nil // the stored version is newer: the upsert tried to insert a second copy
	}
	return err
}

// ReplaceAtVersion overwrites the record only if it is still at version. No match is not an error.
func (r *RecordsRepo) ReplaceAtVersion(ctx context.Context, rec models.Record, version int64) error {
	_, err := r.coll.ReplaceOne(ctx, bson.M{"_id": rec.Key, "version": version}, rec)
	return err
}

// DeleteAtVersion removes the record only if it is still at version. No match is not an error.
func (r *RecordsRepo) DeleteAtVersion(ctx context.Context, key string, version int64) error {
	_, err := r.coll.DeleteOne(ctx, bson.M{"_id": key, "version": version})
	return err
}
