// Package middleware holds HTTP wrappers shared by every route.
package middleware

import (
	"crypto/subtle"
	"net/http"
)

// InternalToken rejects requests whose X-Internal-Token header does not match token.
// The comparison is constant-time so response timing never leaks the token.
func InternalToken(token string, next http.Handler) http.Handler {
	want := []byte(token)
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		got := []byte(r.Header.Get("X-Internal-Token"))
		if subtle.ConstantTimeCompare(got, want) != 1 {
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(http.StatusUnauthorized)
			_, _ = w.Write([]byte(`{"error":"missing or invalid X-Internal-Token"}` + "\n"))
			return
		}
		next.ServeHTTP(w, r)
	})
}
