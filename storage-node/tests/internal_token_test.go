package tests

import (
	"net/http"
	"net/http/httptest"
	"testing"

	"storage-node/services/middleware"
)

func TestInternalToken(t *testing.T) {
	ok := http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) { w.WriteHeader(http.StatusOK) })
	h := middleware.InternalToken("secret", ok)

	for token, want := range map[string]int{"secret": 200, "wrong": 401, "": 401, "secret2": 401} {
		req := httptest.NewRequest(http.MethodGet, "/internal/data/k", nil)
		if token != "" {
			req.Header.Set("X-Internal-Token", token)
		}
		rec := httptest.NewRecorder()
		h.ServeHTTP(rec, req)
		if rec.Code != want {
			t.Errorf("token %q: got %d, want %d", token, rec.Code, want)
		}
	}
}
