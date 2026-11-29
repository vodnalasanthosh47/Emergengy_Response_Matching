package controllers

import (
	"net/http"

	"storage-node/models"
	"storage-node/services"
)

// AdminController serves the endpoints only the Coordinator calls.
type AdminController struct {
	admin *services.AdminService
}

func NewAdminController(admin *services.AdminService) *AdminController {
	return &AdminController{admin: admin}
}

// Term handles POST /internal/admin/term {term}.
func (c *AdminController) Term(w http.ResponseWriter, r *http.Request) {
	var body models.TermRequest
	if !decode(w, r, &body) {
		return
	}
	writeResult(w, c.admin.RaiseTerm(r.Context(), body.Term))
}

// SyncState handles POST /internal/admin/sync-state {action, wipe, term}.
func (c *AdminController) SyncState(w http.ResponseWriter, r *http.Request) {
	var body models.SyncStateRequest
	if !decode(w, r, &body) {
		return
	}
	writeResult(w, c.admin.SetSyncState(r.Context(), body))
}
