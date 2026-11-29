package cluster

import (
	"log"

	"storage-coordinator-service/models"
)

// StateStore saves the few numbers that must survive a Coordinator restart
// (repository.StateFile in production, an in-memory fake in tests).
type StateStore interface {
	Load() (models.SavedState, error)
	Save(models.SavedState) error
}

// restore copies saved terms into the fresh shards. Called from New, before anything else runs.
func (c *Cluster) restore(saved models.SavedState) {
	for _, ss := range saved.Shards {
		if ss.ID < 0 || ss.ID >= len(c.shards) {
			continue
		}
		c.shards[ss.ID].Term = ss.Term
		c.shards[ss.ID].LastAckTerm = ss.LastAckTerm
	}
}

// persist writes every shard's term and lastAckTerm. Caller holds mu, so saves land in the same
// order as the changes they record.
func (c *Cluster) persist() error {
	saved := models.SavedState{}
	for _, s := range c.shards {
		saved.Shards = append(saved.Shards, models.SavedShard{ID: s.ID, Term: s.Term, LastAckTerm: s.LastAckTerm})
	}
	err := c.store.Save(saved)
	if err != nil {
		log.Printf("CRITICAL: could not save shard state: %v", err)
	}
	return err
}
