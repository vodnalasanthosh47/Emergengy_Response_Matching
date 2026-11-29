package services

import (
	"context"
	"time"

	"storage-node/models"
	"storage-node/repository"
)

type SyncService struct {
	records *repository.RecordsRepo
}

func NewSyncService(records *repository.RecordsRepo) *SyncService {
	return &SyncService{records: records}
}

// Stream sends every record changed at or after since to emit, oldest first, tombstones
// included. With keysOnly it sends just {key, version} (used by the repair pass).
func (s *SyncService) Stream(ctx context.Context, since time.Time, keysOnly bool, emit func(any) error) error {
	return s.records.ScanSince(ctx, since, func(rec models.Record) error {
		if keysOnly {
			return emit(models.SyncKey{Key: rec.Key, Version: rec.Version})
		}
		return emit(rec)
	})
}
