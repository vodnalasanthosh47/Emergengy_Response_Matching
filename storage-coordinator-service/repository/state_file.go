// Package repository is the only code that touches disk.
package repository

import (
	"encoding/json"
	"errors"
	"io/fs"
	"os"
	"path/filepath"

	"storage-coordinator-service/models"
)

// StateFile keeps the Coordinator's SavedState in one small JSON file.
type StateFile struct {
	path string
}

func NewStateFile(path string) *StateFile {
	return &StateFile{path: path}
}

// Load returns an empty state when the file does not exist yet (first start on a fresh disk).
// A file that exists but cannot be read or parsed is an error: guessing would be unsafe.
func (f *StateFile) Load() (models.SavedState, error) {
	var s models.SavedState
	data, err := os.ReadFile(f.path)
	if errors.Is(err, fs.ErrNotExist) {
		return s, nil
	}
	if err != nil {
		return s, err
	}
	return s, json.Unmarshal(data, &s)
}

// Save replaces the file atomically: write a temp file in the same folder, flush it to disk,
// then rename it over the old one. A crash at any point leaves either the old or the new file,
// never half of one. (Rename is only atomic within one disk, hence the same folder.)
func (f *StateFile) Save(s models.SavedState) error {
	data, err := json.MarshalIndent(s, "", "  ")
	if err != nil {
		return err
	}
	dir := filepath.Dir(f.path)
	if err := os.MkdirAll(dir, 0o750); err != nil {
		return err
	}
	tmp, err := os.CreateTemp(dir, ".state-*.tmp")
	if err != nil {
		return err
	}
	defer os.Remove(tmp.Name()) // cleans up on failure; a no-op after the rename

	if _, err := tmp.Write(data); err != nil {
		_ = tmp.Close() // the write error is the one worth returning
		return err
	}
	if err := tmp.Sync(); err != nil {
		_ = tmp.Close() // the sync error is the one worth returning
		return err
	}
	if err := tmp.Close(); err != nil {
		return err
	}
	return os.Rename(tmp.Name(), f.path)
}
