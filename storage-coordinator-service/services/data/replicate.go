package data

import (
	"context"
	"log"
	"net/http"
	"sync"

	"storage-coordinator-service/services/cluster"
)

// replicate sends the primary's copy of the record to every replica at once (one goroutine
// each) and returns the IDs of those that did not take it.
func (s *WriteService) replicate(ctx context.Context, key string, doc []byte, plan cluster.WritePlan) []string {
	var (
		wg     sync.WaitGroup
		mu     sync.Mutex // guards failed: the goroutines append to it concurrently
		failed []string
	)
	for _, r := range plan.Replicas {
		wg.Go(func() {
			resp, err := s.nodes.Put(ctx, r.Address, key, modeReplicate, plan.Term, asJSON(doc))
			if err == nil && resp.Status == http.StatusOK {
				return
			}
			log.Printf("replicate %s to %s failed: %v (status %d)", key, r.ID, err, resp.Status)
			mu.Lock()
			failed = append(failed, r.ID)
			mu.Unlock()
		})
	}
	wg.Wait() // wait for every replica before deciding anything
	return failed
}

// fenceOff handles replicas that missed a write. They are marked DOWN (the term goes up, e.g.
// 5 → 6), then every node still in service is told the new term. Now the ones that missed the
// write hold a lower term, which proves it if they ever come back. A survivor that cannot take
// the term is dropped too, and the loop repeats; if the primary itself cannot take it, the write
// is not acknowledged (503, and the caller retries).
func (s *WriteService) fenceOff(ctx context.Context, shardID int, primaryID string, failed []string) (int64, error) {
	for {
		term, survivors, err := s.cluster.DropNodes(shardID, primaryID, failed)
		if err != nil {
			return 0, err
		}
		failed = nil
		for _, n := range survivors {
			if err := s.nodes.PushTerm(ctx, n.Address, term); err != nil {
				log.Printf("push term %d to %s failed: %v", term, n.ID, err)
				if n.ID == primaryID {
					s.cluster.MarkDown(primaryID)
					return 0, cluster.ErrUnavailable
				}
				failed = append(failed, n.ID)
			}
		}
		if len(failed) == 0 {
			return term, nil
		}
	}
}
