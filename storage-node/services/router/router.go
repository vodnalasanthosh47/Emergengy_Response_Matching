// Package router maps URLs to controller methods.
package router

import (
	"net/http"

	"storage-node/controllers"
	"storage-node/services/middleware"
)

// Handlers groups every controller the router needs.
type Handlers struct {
	Data  *controllers.DataController
	Query *controllers.QueryController
	Sync  *controllers.SyncController
	Admin *controllers.AdminController
}

// New maps routes to handlers. /health is open (for Kubernetes probes); everything under
// /internal/ needs X-Internal-Token.
func New(token string, h Handlers) http.Handler {
	internal := http.NewServeMux()
	internal.HandleFunc("PUT /internal/data/{key}", h.Data.Put)
	internal.HandleFunc("GET /internal/data/{key}", h.Data.Get)
	internal.HandleFunc("POST /internal/query", h.Query.Query)
	internal.HandleFunc("GET /internal/sync", h.Sync.Stream)
	internal.HandleFunc("POST /internal/admin/term", h.Admin.Term)
	internal.HandleFunc("POST /internal/admin/sync-state", h.Admin.SyncState)

	root := http.NewServeMux()
	root.HandleFunc("GET /health", controllers.Health)
	root.Handle("/internal/", middleware.InternalToken(token, internal))
	return root
}
