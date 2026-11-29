package tests

import (
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"storage-node/controllers"
	"storage-node/services"
	"storage-node/services/router"
)

const testToken = "secret"

// newTestServer wires the real router, controllers and services, but with no database behind
// them. Use it only for requests that are rejected before the repository is reached; one that
// gets further will panic and fail the test.
func newTestServer() http.Handler {
	return router.New(testToken, router.Handlers{
		Data: controllers.NewDataController(
			services.NewWriteService(nil, nil),
			services.NewReadService(nil),
		),
		Query: controllers.NewQueryController(services.NewQueryService(nil)),
		Sync:  controllers.NewSyncController(services.NewSyncService(nil)),
		Admin: controllers.NewAdminController(services.NewAdminService(nil, nil)),
	})
}

// call sends one authenticated request and returns the recorded response.
func call(t *testing.T, method, path, body string, headers map[string]string) *httptest.ResponseRecorder {
	t.Helper()
	var reader io.Reader
	if body != "" {
		reader = strings.NewReader(body)
	}
	req := httptest.NewRequest(method, path, reader)
	req.Header.Set("X-Internal-Token", testToken)
	for k, v := range headers {
		req.Header.Set(k, v)
	}
	rec := httptest.NewRecorder()
	newTestServer().ServeHTTP(rec, req)
	return rec
}

// expectError checks the status code and that the body is a JSON {"error": "..."}.
func expectError(t *testing.T, rec *httptest.ResponseRecorder, want int) {
	t.Helper()
	if rec.Code != want {
		t.Fatalf("status: got %d, want %d (body %s)", rec.Code, want, rec.Body)
	}
	var body map[string]string
	if err := json.Unmarshal(rec.Body.Bytes(), &body); err != nil || body["error"] == "" {
		t.Errorf("expected a JSON error body, got %q", rec.Body)
	}
	if ct := rec.Header().Get("Content-Type"); ct != "application/json" {
		t.Errorf("Content-Type: got %q, want application/json", ct)
	}
}
