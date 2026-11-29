package tests

import (
	"net/http"
	"testing"
)

func TestQueryRejectsInvalidJSON(t *testing.T) {
	rec := call(t, http.MethodPost, "/internal/query", `{"filter":`, nil)
	expectError(t, rec, http.StatusBadRequest)
}

// A forbidden filter must be refused with 400 before any database work.
func TestQueryRejectsForbiddenFilters(t *testing.T) {
	cases := map[string]string{
		"value field":      `{"filter": {"value.secret": "x"}}`,
		"deleted field":    `{"filter": {"deleted": true}}`,
		"$where":           `{"filter": {"$where": "sleep(1000)"}}`,
		"$regex operator":  `{"filter": {"indexes.status": {"$regex": ".*"}}}`,
		"$ne operator":     `{"filter": {"indexes.status": {"$ne": "x"}}}`,
		"bad updatedAt":    `{"filter": {"updatedAt": {"$gt": 12345}}}`,
		"null value":       `{"filter": {"indexes.status": null}}`,
		"array as value":   `{"filter": {"indexes.status": ["a", "b"]}}`,
		"nested $in value": `{"filter": {"indexes.status": {"$in": [{"a": 1}]}}}`,
	}
	for name, body := range cases {
		t.Run(name, func(t *testing.T) {
			expectError(t, call(t, http.MethodPost, "/internal/query", body, nil), http.StatusBadRequest)
		})
	}
}
