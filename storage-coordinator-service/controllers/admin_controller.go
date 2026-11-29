package controllers

import (
	"net/http"
	"strconv"

	"storage-coordinator-service/services/cluster"
)

// AdminController serves operator-only actions.
type AdminController struct {
	cluster *cluster.Cluster
}

func NewAdminController(c *cluster.Cluster) *AdminController {
	return &AdminController{cluster: c}
}

// ForceElect handles POST /internal/admin/force-elect/{shardId}.
func (c *AdminController) ForceElect(w http.ResponseWriter, r *http.Request) {
	shardID, err := strconv.Atoi(r.PathValue("shardId"))
	if err != nil {
		writeError(w, http.StatusBadRequest, "shardId must be a number")
		return
	}
	primary, err := c.cluster.ForceElect(shardID)
	if err != nil {
		writeServiceError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"shardId": shardID, "primary": primary})
}
