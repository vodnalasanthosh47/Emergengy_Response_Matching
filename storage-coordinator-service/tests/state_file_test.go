package tests

import (
	"os"
	"path/filepath"
	"testing"

	"storage-coordinator-service/models"
	"storage-coordinator-service/repository"
)

// First start on an empty disk: no file is not an error.
func TestStateFileMissingIsEmpty(t *testing.T) {
	f := repository.NewStateFile(filepath.Join(t.TempDir(), "state.json"))
	s, err := f.Load()
	if err != nil || len(s.Shards) != 0 {
		t.Errorf("got %+v, %v", s, err)
	}
}

func TestStateFileRoundTrip(t *testing.T) {
	dir := t.TempDir()
	f := repository.NewStateFile(filepath.Join(dir, "sub", "state.json")) // folder is created
	want := models.SavedState{Shards: []models.SavedShard{{ID: 0, Term: 7, LastAckTerm: ptr(5)}, {ID: 1, Term: 2}}}

	if err := f.Save(want); err != nil {
		t.Fatal(err)
	}
	got, err := f.Load()
	if err != nil {
		t.Fatal(err)
	}
	if len(got.Shards) != 2 || got.Shards[0].Term != 7 || *got.Shards[0].LastAckTerm != 5 || got.Shards[1].LastAckTerm != nil {
		t.Errorf("got %+v", got)
	}

	// The temp file is renamed away: only state.json is left.
	entries, _ := os.ReadDir(filepath.Join(dir, "sub"))
	if len(entries) != 1 || entries[0].Name() != "state.json" {
		t.Errorf("leftover files: %v", entries)
	}
}

// A damaged file must stop the Coordinator, not be silently treated as empty.
func TestStateFileCorruptIsError(t *testing.T) {
	path := filepath.Join(t.TempDir(), "state.json")
	_ = os.WriteFile(path, []byte("{not json"), 0o644)
	if _, err := repository.NewStateFile(path).Load(); err == nil {
		t.Error("expected an error")
	}
}
