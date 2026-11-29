package controllers

import (
	"net/http"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/data"
)

// QueryController serves filtered searches across shards.
type QueryController struct {
	queries *data.QueryService
}

func NewQueryController(queries *data.QueryService) *QueryController {
	return &QueryController{queries: queries}
}

// Query handles POST /internal/query {filter, limit} → {docs, partial, truncated}.
// A shard that cannot answer makes the result partial rather than failing the whole query.
func (c *QueryController) Query(w http.ResponseWriter, r *http.Request) {
	var body models.QueryRequest
	if !decode(w, r, &body) {
		return
	}
	resp, err := c.queries.Query(r.Context(), body)
	if err != nil {
		writeServiceError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, resp)
}
