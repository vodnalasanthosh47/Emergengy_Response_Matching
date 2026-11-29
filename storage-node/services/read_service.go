package services

import (
	"context"
	"errors"

	"go.mongodb.org/mongo-driver/v2/mongo"

	"storage-node/models"
	"storage-node/repository"
)

type ReadService struct {
	records *repository.RecordsRepo
}

func NewReadService(records *repository.RecordsRepo) *ReadService {
	return &ReadService{records: records}
}

// Get returns one record. Tombstones count as not found unless raw is set
// (the Coordinator uses raw reads to compare versions during repair).
func (s *ReadService) Get(ctx context.Context, key string, raw bool) (models.Record, error) {
	rec, err := s.records.Get(ctx, key)
	if errors.Is(err, mongo.ErrNoDocuments) || (err == nil && rec.Deleted && !raw) {
		return models.Record{}, ErrNotFound
	}
	return rec, err
}
