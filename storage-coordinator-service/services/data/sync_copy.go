package data

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"time"

	"storage-coordinator-service/models"
)

// Sync writes carry no term: the node ignores terms while syncing and gets the real one at
// "complete".
const noTerm = 0

// copyFromPrimary streams every record the primary changed since the start of the window
// (tombstones included) and writes it to the node in replicate mode, which never overwrites a
// newer version (a live write may have got there first). Returns the keys it copied.
func (s *SyncService) copyFromPrimary(ctx context.Context, p, n models.Node, since time.Time) (map[string]bool, error) {
	seen := map[string]bool{}
	err := s.nodes.Stream(ctx, p.Address, since, false, func(line []byte) error {
		var rec struct {
			Key string `json:"key"`
		}
		if err := json.Unmarshal(line, &rec); err != nil || rec.Key == "" {
			return fmt.Errorf("bad sync line from %s: %q", p.ID, line)
		}
		if err := s.write(ctx, n, rec.Key, modeReplicate, asJSON(line)); err != nil {
			return err
		}
		seen[rec.Key] = true
		return nil
	})
	return seen, err
}

// repair handles keys the node changed in the window that the primary did not send: writes
// only the node got (e.g. it was primary and crashed before replicating). The primary's copy
// wins; if the primary has no such record, the node's copy is deleted. Each fix only applies
// if the node's record is still at the version we saw, so it never undoes a live write.
func (s *SyncService) repair(ctx context.Context, p, n models.Node, since time.Time, seen map[string]bool) error {
	return s.nodes.Stream(ctx, n.Address, since, true, func(line []byte) error {
		var k models.SyncKey
		if err := json.Unmarshal(line, &k); err != nil || k.Key == "" {
			return fmt.Errorf("bad sync line from %s: %q", n.ID, line)
		}
		if seen[k.Key] {
			return nil
		}
		resp, err := s.nodes.GetRaw(ctx, p.Address, k.Key)
		if err != nil {
			return err
		}
		fix := models.RepairWrite{ExpectedVersion: k.Version} // Doc stays null: delete
		switch resp.Status {
		case http.StatusOK:
			fix.Doc = resp.Body
		case http.StatusNotFound:
		default:
			return fmt.Errorf("read %s from %s: status %d", k.Key, p.ID, resp.Status)
		}
		return s.write(ctx, n, k.Key, modeRepair, fix)
	})
}

// write sends one sync write to the node and treats anything but 200 as a failed sync.
func (s *SyncService) write(ctx context.Context, n models.Node, key, mode string, body any) error {
	resp, err := s.nodes.Put(ctx, n.Address, key, mode, noTerm, body)
	if err != nil {
		return err
	}
	if resp.Status != http.StatusOK {
		return fmt.Errorf("%s %s on %s: status %d", mode, key, n.ID, resp.Status)
	}
	return nil
}
