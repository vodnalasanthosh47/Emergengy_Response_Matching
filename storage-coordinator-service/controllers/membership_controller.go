package controllers

import (
	"net/http"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/cluster"
)

// MembershipController serves the endpoints storage nodes call to join and stay alive.
type MembershipController struct {
	cluster *cluster.Cluster
}

func NewMembershipController(c *cluster.Cluster) *MembershipController {
	return &MembershipController{cluster: c}
}

// Register handles POST /internal/nodes/register.
func (c *MembershipController) Register(w http.ResponseWriter, r *http.Request) {
	var body models.RegisterRequest
	if !decode(w, r, &body) {
		return
	}
	resp, err := c.cluster.Register(body)
	if err != nil {
		writeServiceError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, resp)
}

// Heartbeat handles POST /internal/nodes/heartbeat. 404 tells the node to register again.
func (c *MembershipController) Heartbeat(w http.ResponseWriter, r *http.Request) {
	var body models.HeartbeatRequest
	if !decode(w, r, &body) {
		return
	}
	resp, err := c.cluster.Heartbeat(body)
	if err != nil {
		writeServiceError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, resp)
}
