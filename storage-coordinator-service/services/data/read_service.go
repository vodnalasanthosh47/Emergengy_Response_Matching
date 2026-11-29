package data

import (
	"context"
	"log"
	"net/http"

	"storage-coordinator-service/services/cluster"
)

// ReadService answers GET /internal/data/{key} by asking the shard's nodes in turn.
type ReadService struct {
	cluster    *cluster.Cluster
	nodes      *NodeAPI
	shardCount int
}

func NewReadService(c *cluster.Cluster, nodes *NodeAPI, shardCount int) *ReadService {
	return &ReadService{cluster: c, nodes: nodes, shardCount: shardCount}
}

// Get returns the first real answer (200 or 404) from the primary or an ACTIVE replica.
// A node that cannot be reached is marked DOWN on the spot; if no node answers, the shard is
// unavailable (503) and the caller retries later.
func (s *ReadService) Get(ctx context.Context, key string) (NodeResponse, error) {
	shardID, err := ShardFor(key, s.shardCount)
	if err != nil {
		return NodeResponse{}, err
	}

	for _, n := range s.cluster.ReadTargets(shardID) {
		resp, err := s.nodes.Get(ctx, n.Address, key)
		if ctx.Err() != nil {
			return NodeResponse{}, ctx.Err() // the caller gave up; not the node's fault
		}
		if err != nil {
			log.Printf("read %s: node %s unreachable: %v", key, n.ID, err)
			s.cluster.MarkDown(n.ID)
			continue
		}
		if resp.Status == http.StatusOK || resp.Status == http.StatusNotFound {
			return resp, nil
		}
		// The node is alive but failing (e.g. its mongod is down): try the next one.
		log.Printf("read %s: node %s answered %d", key, n.ID, resp.Status)
	}
	return NodeResponse{}, cluster.ErrUnavailable
}
