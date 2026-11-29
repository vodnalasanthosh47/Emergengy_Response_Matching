package services

import (
	"context"
	"fmt"

	"storage-node/models"
	"storage-node/repository"
)

type AdminService struct {
	records *repository.RecordsRepo
	meta    *repository.MetaRepo
}

func NewAdminService(records *repository.RecordsRepo, meta *repository.MetaRepo) *AdminService {
	return &AdminService{records: records, meta: meta}
}

// RaiseTerm stores a newer shard term pushed by the Coordinator after a failed replica write.
func (s *AdminService) RaiseTerm(ctx context.Context, term int64) error {
	return s.meta.RaiseTerm(ctx, term)
}

// SetSyncState starts or finishes a recovery sync.
func (s *AdminService) SetSyncState(ctx context.Context, req models.SyncStateRequest) error {
	switch req.Action {
	case models.SyncBegin:
		if req.Wipe {
			return s.beginWiped(ctx)
		}
		upTo, err := s.records.MaxUpdatedAt(ctx)
		if err != nil {
			return err
		}
		return s.meta.BeginSync(ctx, upTo)
	case models.SyncComplete:
		return s.meta.CompleteSync(ctx, req.Term)
	}
	return fmt.Errorf("%w: action must be begin or complete", ErrBadRequest)
}

// beginWiped flags the node as syncing before deleting anything. If it crashes halfway through
// the delete, it restarts still flagged as syncing instead of passing off leftover records as
// up to date.
func (s *AdminService) beginWiped(ctx context.Context) error {
	if err := s.meta.BeginWipedSync(ctx); err != nil {
		return err
	}
	return s.records.DeleteAll(ctx)
}

// Freshness reports the node's term and how far its data is known correct. While syncing that
// is the frozen consistentUpTo; otherwise it is the newest record's updatedAt.
func (s *AdminService) Freshness(ctx context.Context) (models.Freshness, error) {
	m, err := s.meta.Get(ctx)
	if err != nil {
		return models.Freshness{}, err
	}
	if m.Syncing {
		return models.Freshness{Term: m.Term, ConsistentUpTo: m.ConsistentUpTo}, nil
	}
	upTo, err := s.records.MaxUpdatedAt(ctx)
	return models.Freshness{Term: m.Term, ConsistentUpTo: upTo}, err
}
