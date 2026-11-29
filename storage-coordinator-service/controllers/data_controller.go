package controllers

import (
	"net/http"
	"strconv"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/data"
)

// DataController is the storage API the other services call: one key at a time.
type DataController struct {
	reads  *data.ReadService
	writes *data.WriteService
}

func NewDataController(reads *data.ReadService, writes *data.WriteService) *DataController {
	return &DataController{reads: reads, writes: writes}
}

// Get handles GET /internal/data/{key}. The storage node's answer (200 or 404) is passed
// through unchanged.
func (c *DataController) Get(w http.ResponseWriter, r *http.Request) {
	resp, err := c.reads.Get(r.Context(), r.PathValue("key"))
	writeNodeResponse(w, resp, err)
}

// Put handles PUT /internal/data/{key} {value, indexes, expectedVersion}.
// 200 with the stored record, 409 if expectedVersion is stale, 503 if the shard is unavailable.
func (c *DataController) Put(w http.ResponseWriter, r *http.Request) {
	var body models.WriteRequest
	if !decode(w, r, &body) {
		return
	}
	resp, err := c.writes.Put(r.Context(), r.PathValue("key"), body)
	writeNodeResponse(w, resp, err)
}

// Delete handles DELETE /internal/data/{key}?expectedVersion=v.
func (c *DataController) Delete(w http.ResponseWriter, r *http.Request) {
	version, err := strconv.ParseInt(r.URL.Query().Get("expectedVersion"), 10, 64)
	if err != nil {
		writeError(w, http.StatusBadRequest, "expectedVersion query parameter is required")
		return
	}
	resp, err := c.writes.Delete(r.Context(), r.PathValue("key"), version)
	writeNodeResponse(w, resp, err)
}

// writeNodeResponse passes a storage node's answer through, or maps the service error.
func writeNodeResponse(w http.ResponseWriter, resp data.NodeResponse, err error) {
	if err != nil {
		writeServiceError(w, err)
		return
	}
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(resp.Status)
	_, _ = w.Write(resp.Body)
}
