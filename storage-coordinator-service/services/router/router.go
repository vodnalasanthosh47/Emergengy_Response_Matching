// Package router maps URLs to controller methods.
package router

import (
	"net/http"

	"storage-coordinator-service/controllers"
	"storage-coordinator-service/services/middleware"
)

// Handlers groups every controller the router needs.
type Handlers struct {
	Membership *controllers.MembershipController
	Cluster    *controllers.ClusterController
	Admin      *controllers.AdminController
	Data       *controllers.DataController
	Query      *controllers.QueryController
}

// New maps routes to handlers. /health is open (for Kubernetes probes); everything under
// /internal/ needs X-Internal-Token.
func New(token string, h Handlers) http.Handler {
	internal := http.NewServeMux()
	internal.HandleFunc("POST /internal/nodes/register", h.Membership.Register)
	internal.HandleFunc("POST /internal/nodes/heartbeat", h.Membership.Heartbeat)
	internal.HandleFunc("GET /internal/cluster", h.Cluster.View)
	internal.HandleFunc("GET /internal/data/{key}", h.Data.Get)
	internal.HandleFunc("PUT /internal/data/{key}", h.Data.Put)
	internal.HandleFunc("DELETE /internal/data/{key}", h.Data.Delete)
	internal.HandleFunc("POST /internal/query", h.Query.Query)
	internal.HandleFunc("POST /internal/admin/force-elect/{shardId}", h.Admin.ForceElect)

	root := http.NewServeMux()
	root.HandleFunc("GET /health", controllers.Health)
	root.Handle("/internal/", middleware.InternalToken(token, internal))
	return root
}
