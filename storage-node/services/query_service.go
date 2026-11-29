package services

import (
	"context"

	"storage-node/models"
	"storage-node/repository"
)

const (
	defaultQueryLimit = 100
	maxQueryLimit     = 1000
)

type QueryService struct {
	records *repository.RecordsRepo
}

func NewQueryService(records *repository.RecordsRepo) *QueryService {
	return &QueryService{records: records}
}

// Query returns live records matching the filter, capped at maxQueryLimit.
func (s *QueryService) Query(ctx context.Context, q models.QueryRequest) ([]models.Record, error) {
	filter, err := BuildFilter(q.Filter)
	if err != nil {
		return nil, err
	}
	limit := q.Limit
	if limit <= 0 {
		limit = defaultQueryLimit
	}
	return s.records.Find(ctx, filter, min(limit, maxQueryLimit))
}
