package tests

import (
	"net/http"
	"testing"
)

func TestSyncStateRejectsUnknownAction(t *testing.T) {
	for _, body := range []string{`{"action": "pause"}`, `{"action": ""}`, `{}`} {
		t.Run(body, func(t *testing.T) {
			expectError(t, call(t, http.MethodPost, "/internal/admin/sync-state", body, nil), http.StatusBadRequest)
		})
	}
}

func TestAdminRejectsInvalidJSON(t *testing.T) {
	for _, path := range []string{"/internal/admin/term", "/internal/admin/sync-state"} {
		t.Run(path, func(t *testing.T) {
			expectError(t, call(t, http.MethodPost, path, `not json`, nil), http.StatusBadRequest)
		})
	}
}

func TestTermRejectsNonNumericTerm(t *testing.T) {
	expectError(t, call(t, http.MethodPost, "/internal/admin/term", `{"term": "7"}`, nil), http.StatusBadRequest)
}
