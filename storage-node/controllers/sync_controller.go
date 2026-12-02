package controllers

import (
	"encoding/json"
	"log"
	"net/http"
	"time"

	"storage-node/services"
)

// flushEvery is how many lines are written before pushing them to the client.
const flushEvery = 100

type SyncController struct {
	sync *services.SyncService
}

func NewSyncController(sync *services.SyncService) *SyncController {
	return &SyncController{sync: sync}
}

// Stream handles GET /internal/sync?since=<RFC 3339>&keysOnly=true, answering with NDJSON
// (one JSON record per line). No since means "everything".
func (c *SyncController) Stream(w http.ResponseWriter, r *http.Request) {
	since, ok := parseSince(w, r.URL.Query().Get("since"))
	if !ok {
		return
	}
	keysOnly := r.URL.Query().Get("keysOnly") == "true"

	w.Header().Set("Content-Type", "application/x-ndjson")
	enc := json.NewEncoder(w) // Encode adds the trailing newline
	flusher, _ := w.(http.Flusher)
	lines := 0

	err := c.sync.Stream(r.Context(), since, keysOnly, func(item any) error {
		if err := enc.Encode(item); err != nil {
			return err
		}
		if lines++; flusher != nil && lines%flushEvery == 0 {
			flusher.Flush()
		}
		return nil
	})
	// Headers are already sent, so the only way to report a failure is to drop the connection:
	// ending the response normally would look like a complete stream. The Coordinator sees the
	// broken connection as a failed sync and retries.
	if err != nil {
		log.Printf("sync stream stopped after %d lines: %v", lines, err) // since is caller input: not logged
		panic(http.ErrAbortHandler)                                      // net/http aborts the response without logging a stack trace
	}
}

func parseSince(w http.ResponseWriter, raw string) (time.Time, bool) {
	if raw == "" {
		return time.Time{}, true
	}
	t, err := time.Parse(time.RFC3339Nano, raw)
	if err != nil {
		writeError(w, http.StatusBadRequest, "since must be an RFC 3339 timestamp")
		return t, false
	}
	return t, true
}
