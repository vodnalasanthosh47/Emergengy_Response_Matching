package data

import (
	"context"
	"encoding/json"
	"fmt"
	"log"
	"net/http"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/cluster"
)

// Write modes understood by storage nodes (X-Write-Mode).
const (
	modeCAS       = "cas"       // on the primary: checks expectedVersion
	modeReplicate = "replicate" // a copy of the primary's result: never overwrites a newer version
	modeRepair    = "repair"    // a recovery-sync fix: applies only at the expected version
)

// WriteService answers PUT and DELETE /internal/data/{key}: write on the primary, copy to every
// replica, and only then acknowledge.
type WriteService struct {
	cluster    *cluster.Cluster
	nodes      *NodeAPI
	shardCount int
}

func NewWriteService(c *cluster.Cluster, nodes *NodeAPI, shardCount int) *WriteService {
	return &WriteService{cluster: c, nodes: nodes, shardCount: shardCount}
}

// Put creates or updates a record. A 409 (or other 4xx) from the primary is passed back as is.
func (s *WriteService) Put(ctx context.Context, key string, w models.WriteRequest) (NodeResponse, error) {
	shardID, err := ShardFor(key, s.shardCount)
	if err != nil {
		return NodeResponse{}, err
	}
	plan, err := s.cluster.WriteTargets(shardID)
	if err != nil {
		return NodeResponse{}, err
	}

	// 1. The primary checks expectedVersion and applies the write.
	resp, err := s.nodes.Put(ctx, plan.Primary.Address, key, modeCAS, plan.Term, w)
	if ctx.Err() != nil {
		return NodeResponse{}, ctx.Err()
	}
	if err != nil {
		log.Printf("write %s: primary %s unreachable: %v", key, plan.Primary.ID, err)
		s.cluster.MarkDown(plan.Primary.ID)
		return NodeResponse{}, cluster.ErrUnavailable // the caller retries on the new primary
	}
	if resp.Status >= 500 {
		return NodeResponse{}, fmt.Errorf("%w: primary answered %d", cluster.ErrUnavailable, resp.Status)
	}
	if resp.Status != http.StatusOK {
		return resp, nil // 409 conflict, 400 bad body: nothing changed anywhere
	}

	// The primary has the write now, so finish even if the caller hangs up.
	ctx = context.WithoutCancel(ctx)

	// 2. Copy the primary's result to every replica.
	term := plan.Term
	if failed := s.replicate(ctx, key, resp.Body, plan); len(failed) > 0 {
		// 3. Someone missed it: fence them off before saying OK.
		if term, err = s.fenceOff(ctx, shardID, plan.Primary.ID, failed); err != nil {
			return NodeResponse{}, err
		}
	}

	// 4. Remember (on disk) that a write with this term was acknowledged.
	if err := s.cluster.RecordAck(shardID, term); err != nil {
		return NodeResponse{}, err
	}
	return resp, nil
}

// Delete writes a tombstone at expectedVersion. It is an ordinary write, so it is replicated
// the same way; the tombstone is purged by the storage nodes after TOMBSTONE_TTL.
func (s *WriteService) Delete(ctx context.Context, key string, expectedVersion int64) (NodeResponse, error) {
	if expectedVersion <= 0 {
		return NodeResponse{}, fmt.Errorf("%w: expectedVersion must be a positive number", cluster.ErrBadRequest)
	}
	return s.Put(ctx, key, models.WriteRequest{ExpectedVersion: expectedVersion, Deleted: true})
}

// asJSON wraps bytes that are already JSON so they are sent unchanged.
func asJSON(b []byte) json.RawMessage { return json.RawMessage(b) }
