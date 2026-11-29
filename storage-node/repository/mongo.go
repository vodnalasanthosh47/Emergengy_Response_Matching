// Package repository is the only code that talks to MongoDB.
package repository

import (
	"context"

	"go.mongodb.org/mongo-driver/v2/bson"
	"go.mongodb.org/mongo-driver/v2/mongo"
	"go.mongodb.org/mongo-driver/v2/mongo/options"
	"go.mongodb.org/mongo-driver/v2/mongo/writeconcern"
)

// Connect opens the local mongod. Every write waits for the journal (j: true), so an
// acknowledged write survives a crash.
func Connect(ctx context.Context, uri, dbName string) (*mongo.Database, error) {
	wc := &writeconcern.WriteConcern{W: 1, Journal: boolPtr(true)}
	client, err := mongo.Connect(options.Client().ApplyURI(uri).SetWriteConcern(wc))
	if err != nil {
		return nil, err
	}
	if err := client.Ping(ctx, nil); err != nil {
		return nil, err
	}
	return client.Database(dbName), nil
}

// EnsureIndexes creates the indexes queries, sync and purge rely on. Safe to call on every start.
func EnsureIndexes(ctx context.Context, db *mongo.Database) error {
	_, err := db.Collection(recordsColl).Indexes().CreateMany(ctx, []mongo.IndexModel{
		{Keys: bson.D{{Key: "indexes.collection", Value: 1}, {Key: "indexes.geoCell", Value: 1}}},
		{Keys: bson.D{{Key: "indexes.collection", Value: 1}, {Key: "indexes.status", Value: 1}}},
		{Keys: bson.D{{Key: "indexes.collection", Value: 1}, {Key: "indexes.type", Value: 1}, {Key: "indexes.status", Value: 1}}},
		{Keys: bson.D{{Key: "indexes.releasePending", Value: 1}}},
		{Keys: bson.D{{Key: "updatedAt", Value: 1}}},
		{Keys: bson.D{{Key: "deleted", Value: 1}, {Key: "updatedAt", Value: 1}}},
	})
	return err
}

const (
	recordsColl = "records"
	metaColl    = "_meta"
)

func boolPtr(b bool) *bool { return &b }
