package services

import (
	"context"
	"log"
	"time"

	"storage-node/repository"
)

const purgeInterval = time.Hour

// PurgeService permanently removes tombstones older than the TTL. A node that has been out of
// date for longer than the TTL is wiped and fully re-copied, so it can never miss a purged delete.
type PurgeService struct {
	records *repository.RecordsRepo
	ttl     time.Duration
}

func NewPurgeService(records *repository.RecordsRepo, ttl time.Duration) *PurgeService {
	return &PurgeService{records: records, ttl: ttl}
}

// Run purges once an hour until ctx is cancelled.
func (s *PurgeService) Run(ctx context.Context) {
	ticker := time.NewTicker(purgeInterval)
	defer ticker.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			s.purgeOnce(ctx)
		}
	}
}

func (s *PurgeService) purgeOnce(ctx context.Context) {
	n, err := s.records.PurgeTombstones(ctx, time.Now().Add(-s.ttl))
	if err != nil {
		log.Printf("tombstone purge failed: %v", err)
	} else if n > 0 {
		log.Printf("purged %d tombstones older than %v", n, s.ttl)
	}
}
