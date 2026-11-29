package tests

import (
	"net/http"
	"testing"
)

func TestSyncRejectsBadSince(t *testing.T) {
	for _, since := range []string{"yesterday", "2026-11-18", "1731900000", "2026-13-01T00:00:00Z"} {
		t.Run(since, func(t *testing.T) {
			expectError(t, call(t, http.MethodGet, "/internal/sync?since="+since, "", nil), http.StatusBadRequest)
		})
	}
}
