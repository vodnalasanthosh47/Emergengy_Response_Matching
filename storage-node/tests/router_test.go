package tests

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"storage-node/services/router"
)

// The token check runs before any controller, so empty handlers are enough here.
func TestRouterAuth(t *testing.T) {
	h := router.New("secret", router.Handlers{})

	cases := []struct {
		path, token string
		want        int
	}{
		{"/health", "", http.StatusOK},
		{"/internal/data/k", "", http.StatusUnauthorized},
		{"/internal/sync", "wrong", http.StatusUnauthorized},
	}
	for _, c := range cases {
		req := httptest.NewRequest(http.MethodGet, c.path, nil)
		if c.token != "" {
			req.Header.Set("X-Internal-Token", c.token)
		}
		rec := httptest.NewRecorder()
		h.ServeHTTP(rec, req)
		if rec.Code != c.want {
			t.Errorf("%s token=%q: got %d, want %d", c.path, c.token, rec.Code, c.want)
		}
	}
}

func TestRouterHealthBody(t *testing.T) {
	rec := httptest.NewRecorder()
	newTestServer().ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/health", nil))
	if rec.Code != http.StatusOK || !strings.Contains(rec.Body.String(), `"status":"ok"`) {
		t.Errorf("got %d %q", rec.Code, rec.Body)
	}
}

// Wrong methods and unknown paths are answered by the router, after the token check.
func TestRouterMethodsAndPaths(t *testing.T) {
	cases := []struct {
		method, path string
		want         int
	}{
		{http.MethodPost, "/internal/data/k", http.StatusMethodNotAllowed},
		{http.MethodDelete, "/internal/data/k", http.StatusMethodNotAllowed},
		{http.MethodGet, "/internal/query", http.StatusMethodNotAllowed},
		{http.MethodPost, "/internal/sync", http.StatusMethodNotAllowed},
		{http.MethodGet, "/internal/admin/term", http.StatusMethodNotAllowed},
		{http.MethodPost, "/health", http.StatusMethodNotAllowed},
		{http.MethodGet, "/internal/nope", http.StatusNotFound},
		{http.MethodGet, "/internal/data/", http.StatusNotFound},
		{http.MethodGet, "/", http.StatusNotFound},
	}
	for _, c := range cases {
		if rec := call(t, c.method, c.path, "", nil); rec.Code != c.want {
			t.Errorf("%s %s: got %d, want %d", c.method, c.path, rec.Code, c.want)
		}
	}
}

// Without a token, even unknown /internal paths answer 401, so callers learn nothing about routes.
func TestRouterTokenCheckedBeforeRouting(t *testing.T) {
	rec := httptest.NewRecorder()
	newTestServer().ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/internal/nope", nil))
	if rec.Code != http.StatusUnauthorized {
		t.Errorf("got %d, want 401", rec.Code)
	}
}
