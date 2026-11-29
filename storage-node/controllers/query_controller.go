package controllers

import (
	"net/http"

	"storage-node/models"
	"storage-node/services"
)

type QueryController struct {
	queries *services.QueryService
}

func NewQueryController(queries *services.QueryService) *QueryController {
	return &QueryController{queries: queries}
}

// Query handles POST /internal/query {filter, limit}.
func (c *QueryController) Query(w http.ResponseWriter, r *http.Request) {
	var body models.QueryRequest
	if !decode(w, r, &body) {
		return
	}
	recs, err := c.queries.Query(r.Context(), body)
	if err != nil {
		writeServiceError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, recs)
}
