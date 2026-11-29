package controllers

import (
	"net/http"

	"storage-coordinator-service/services/cluster"
)

// ClusterController exposes the Coordinator's view of the cluster, for operators and demos.
type ClusterController struct {
	cluster *cluster.Cluster
}

func NewClusterController(c *cluster.Cluster) *ClusterController {
	return &ClusterController{cluster: c}
}

// View handles GET /internal/cluster: every shard (primary, term, election) and every node.
func (c *ClusterController) View(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, http.StatusOK, c.cluster.View())
}
