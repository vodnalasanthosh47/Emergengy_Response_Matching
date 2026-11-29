package data

import (
	"context"
	"errors"
	"log"
	"time"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/cluster"
)

// SyncService catches a PENDING node up from its shard's primary (recovery sync):
// begin → copy → repair → complete, after which the node is ACTIVE.
type SyncService struct {
	cluster      *cluster.Cluster
	nodes        *NodeAPI
	now          func() time.Time
	tombstoneTTL time.Duration // older data than this cannot be synced by changes: wipe instead
	overlap      time.Duration // start this much before the node's consistentUpTo, to be safe
}

func NewSyncService(c *cluster.Cluster, nodes *NodeAPI, now func() time.Time, tombstoneTTL, overlap time.Duration) *SyncService {
	return &SyncService{cluster: c, nodes: nodes, now: now, tombstoneTTL: tombstoneTTL, overlap: overlap}
}

// Sync catches up one node. On failure the node is marked DOWN: its next heartbeat gets a 404,
// it registers again, and the sync starts over from the top.
func (s *SyncService) Sync(ctx context.Context, nodeID string) {
	plan, err := s.cluster.SyncPlanFor(nodeID)
	if err != nil {
		log.Printf("sync %s skipped: %v", nodeID, err)
		return
	}
	start := s.now()
	err = s.run(ctx, plan)
	switch {
	case err == nil:
		log.Printf("sync %s from %s done in %v", nodeID, plan.Primary.ID, s.now().Sub(start))
	case errors.Is(err, cluster.ErrConflict):
		// The node changed state meanwhile (marked DOWN by a failed write, or re-registered):
		// whoever changed it is now in charge.
		log.Printf("sync %s abandoned: %v", nodeID, err)
	default:
		log.Printf("sync %s failed: %v", nodeID, err)
		s.cluster.MarkDown(nodeID)
	}
}

func (s *SyncService) run(ctx context.Context, plan cluster.SyncPlan) error {
	n, p := plan.Node, plan.Primary
	wipe, since := s.window(n)

	// 1. Begin: the node freezes its consistentUpTo (or wipes itself). From SYNCING on, it also
	//    receives every live write, so nothing new slips past while we copy the old ones.
	if err := s.nodes.SetSyncState(ctx, n.Address, models.SyncStateRequest{Action: models.SyncBegin, Wipe: wipe}); err != nil {
		return err
	}
	if err := s.cluster.StartSyncing(n.ID); err != nil {
		return err
	}

	// 2. Copy what the primary changed in the window.
	seen, err := s.copyFromPrimary(ctx, p, n, since)
	if err != nil {
		return err
	}

	// 3. Repair what only the node changed (a wiped node has nothing to repair).
	if !wipe {
		if err := s.repair(ctx, p, n, since, seen); err != nil {
			return err
		}
	}

	// 4. Complete: the node takes the current term and becomes ACTIVE.
	term := s.cluster.Term(n.ShardID)
	if err := s.nodes.SetSyncState(ctx, n.Address, models.SyncStateRequest{Action: models.SyncComplete, Term: term}); err != nil {
		return err
	}
	return s.cluster.FinishSyncing(n.ID, term)
}

// window decides where the sync starts. Normally just before the node's consistentUpTo. But
// tombstones are purged after TOMBSTONE_TTL, so for older (or no) data the primary can no
// longer say what was deleted: then the node is wiped and copied from the beginning.
func (s *SyncService) window(n models.Node) (wipe bool, since time.Time) {
	if n.ConsistentUpTo == nil || n.ConsistentUpTo.Before(s.now().Add(-s.tombstoneTTL)) {
		return true, time.Time{}
	}
	return false, n.ConsistentUpTo.Add(-s.overlap)
}
