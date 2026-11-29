package repository

import (
	"context"
	"errors"

	"go.mongodb.org/mongo-driver/v2/bson"
	"go.mongodb.org/mongo-driver/v2/mongo"

	"storage-node/models"
)

type MetaRepo struct {
	coll *mongo.Collection
}

func NewMetaRepo(db *mongo.Database) *MetaRepo {
	return &MetaRepo{coll: db.Collection(metaColl)}
}

// LoadOrCreate returns the node's meta document, creating {term: 0, syncing: false} on first start.
func (r *MetaRepo) LoadOrCreate(ctx context.Context) (models.Meta, error) {
	m, err := r.Get(ctx)
	if !errors.Is(err, mongo.ErrNoDocuments) {
		return m, err
	}
	m = models.Meta{ID: models.MetaID}
	if _, err := r.coll.InsertOne(ctx, m); err != nil && !mongo.IsDuplicateKeyError(err) {
		return m, err
	}
	return r.Get(ctx)
}

func (r *MetaRepo) Get(ctx context.Context) (models.Meta, error) {
	var m models.Meta
	err := r.coll.FindOne(ctx, bson.M{"_id": models.MetaID}).Decode(&m)
	return m, err
}

// RaiseTerm stores term if it is higher than the current one. A syncing node keeps its term
// until the sync completes, so it never claims to be up to date too early.
func (r *MetaRepo) RaiseTerm(ctx context.Context, term int64) error {
	_, err := r.coll.UpdateOne(ctx,
		bson.M{"_id": models.MetaID, "syncing": false, "term": bson.M{"$lt": term}},
		bson.M{"$set": bson.M{"term": term}})
	return err
}
