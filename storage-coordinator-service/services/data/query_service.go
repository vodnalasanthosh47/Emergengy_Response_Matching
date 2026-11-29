package data

import (
	"context"
	"encoding/json"
	"fmt"
	"log"
	"net/http"
	"sync"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/cluster"
)

// Same limits as the storage nodes, so "a shard returned exactly limit docs" means truncated.
const (
	defaultQueryLimit = 100
	maxQueryLimit     = 1000
)

// QueryService answers POST /internal/query by asking every relevant shard at once and
// combining what comes back.
type QueryService struct {
	cluster    *cluster.Cluster
	nodes      *NodeAPI
	shardCount int
}

func NewQueryService(c *cluster.Cluster, nodes *NodeAPI, shardCount int) *QueryService {
	return &QueryService{cluster: c, nodes: nodes, shardCount: shardCount}
}

// shardResult is one shard's answer.
type shardResult struct {
	docs     []json.RawMessage
	missing  bool  // no node of the shard could answer
	badQuery error // the node rejected the filter (400)
}

func (s *QueryService) Query(ctx context.Context, q models.QueryRequest) (models.QueryResponse, error) {
	if q.Limit <= 0 {
		q.Limit = defaultQueryLimit
	}
	q.Limit = min(q.Limit, maxQueryLimit)

	// Scatter: one goroutine per shard. Each writes only its own slot, so no mutex is needed.
	shards := queryShards(q.Filter, s.shardCount)
	results := make([]shardResult, len(shards))
	var wg sync.WaitGroup
	for i, shardID := range shards {
		wg.Go(func() { results[i] = s.queryShard(ctx, shardID, q) })
	}
	wg.Wait()

	// Gather.
	out := models.QueryResponse{Docs: []json.RawMessage{}}
	for _, r := range results {
		switch {
		case r.badQuery != nil:
			return models.QueryResponse{}, r.badQuery
		case r.missing:
			out.Partial = true
		default:
			out.Docs = append(out.Docs, r.docs...)
			if int64(len(r.docs)) >= q.Limit {
				out.Truncated = true
			}
		}
	}
	return out, nil
}

// queryShard asks the shard's primary, then its ACTIVE replicas, until one answers.
func (s *QueryService) queryShard(ctx context.Context, shardID int, q models.QueryRequest) shardResult {
	for _, n := range s.cluster.ReadTargets(shardID) {
		resp, err := s.nodes.Query(ctx, n.Address, q)
		if ctx.Err() != nil {
			return shardResult{missing: true}
		}
		if err != nil {
			log.Printf("query shard %d: node %s unreachable: %v", shardID, n.ID, err)
			s.cluster.MarkDown(n.ID)
			continue
		}
		switch resp.Status {
		case http.StatusOK:
			var docs []json.RawMessage
			if err := json.Unmarshal(resp.Body, &docs); err != nil {
				log.Printf("query shard %d: bad answer from %s: %v", shardID, n.ID, err)
				continue
			}
			return shardResult{docs: docs}
		case http.StatusBadRequest:
			return shardResult{badQuery: fmt.Errorf("%w: %s", cluster.ErrBadRequest, resp.Body)}
		default:
			log.Printf("query shard %d: node %s answered %d", shardID, n.ID, resp.Status)
		}
	}
	return shardResult{missing: true}
}
