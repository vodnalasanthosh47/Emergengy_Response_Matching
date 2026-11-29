package services

import (
	"context"
	"errors"
	"time"

	"go.mongodb.org/mongo-driver/v2/bson"
	"go.mongodb.org/mongo-driver/v2/mongo"

	"storage-node/models"
	"storage-node/repository"
)

type WriteService struct {
	records *repository.RecordsRepo
	meta    *repository.MetaRepo
}

func NewWriteService(records *repository.RecordsRepo, meta *repository.MetaRepo) *WriteService {
	return &WriteService{records: records, meta: meta}
}

// AcceptTerm persists a newer shard term before any data is written, so a node that acked a
// write always reports at least that write's term.
func (s *WriteService) AcceptTerm(ctx context.Context, term int64) error {
	if term <= 0 {
		return nil
	}
	return s.meta.RaiseTerm(ctx, term)
}

// CAS creates (expectedVersion 0) or updates/deletes a record at the expected version.
func (s *WriteService) CAS(ctx context.Context, key string, w models.CASWrite) (models.Record, error) {
	if w.ExpectedVersion == 0 {
		return s.create(ctx, key, w)
	}
	rec, err := s.records.UpdateIf(ctx,
		bson.M{"_id": key, "version": w.ExpectedVersion},
		bson.M{"value": w.Value, "indexes": w.Indexes, "deleted": w.Deleted, "updatedAt": now()})
	return rec, conflictIfMissing(err)
}

// create inserts a new record. If the key exists only as a tombstone, it is brought back.
func (s *WriteService) create(ctx context.Context, key string, w models.CASWrite) (models.Record, error) {
	rec := models.Record{Key: key, Value: w.Value, Indexes: w.Indexes, Version: 1, UpdatedAt: now()}
	err := s.records.Insert(ctx, rec)
	if err == nil {
		return rec, nil
	}
	if !mongo.IsDuplicateKeyError(err) {
		return rec, err
	}
	rec, err = s.records.UpdateIf(ctx,
		bson.M{"_id": key, "deleted": true},
		bson.M{"value": w.Value, "indexes": w.Indexes, "deleted": false, "updatedAt": now()})
	return rec, conflictIfMissing(err)
}

// Replicate stores the primary's copy unless this node already has a newer version.
func (s *WriteService) Replicate(ctx context.Context, key string, rec models.Record) error {
	rec.Key = key
	return s.records.ReplaceIfNotNewer(ctx, rec)
}

// Repair applies a recovery fix only if the record is still at the version the Coordinator saw.
// No match means a newer replicated write already landed, which is fine.
func (s *WriteService) Repair(ctx context.Context, key string, w models.RepairWrite) error {
	if w.Doc == nil {
		return s.records.DeleteAtVersion(ctx, key, w.ExpectedVersion)
	}
	w.Doc.Key = key
	return s.records.ReplaceAtVersion(ctx, *w.Doc, w.ExpectedVersion)
}

func conflictIfMissing(err error) error {
	if errors.Is(err, mongo.ErrNoDocuments) {
		return ErrConflict
	}
	return err
}

// now is truncated to milliseconds, the precision Mongo stores, so values round-trip exactly.
func now() time.Time {
	return time.Now().UTC().Truncate(time.Millisecond)
}
