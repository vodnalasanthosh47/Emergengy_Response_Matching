package controllers

import (
	"encoding/json"
	"net/http"
	"strconv"

	"storage-node/models"
	"storage-node/services"
)

type DataController struct {
	writes *services.WriteService
	reads  *services.ReadService
}

func NewDataController(writes *services.WriteService, reads *services.ReadService) *DataController {
	return &DataController{writes: writes, reads: reads}
}

// Put handles PUT /internal/data/{key}. Headers: X-Write-Mode (cas|replicate|repair), X-Term.
func (c *DataController) Put(w http.ResponseWriter, r *http.Request) {
	ctx, key := r.Context(), r.PathValue("key")

	term, _ := strconv.ParseInt(r.Header.Get("X-Term"), 10, 64)
	if err := c.writes.AcceptTerm(ctx, term); err != nil {
		writeServiceError(w, err)
		return
	}

	switch r.Header.Get("X-Write-Mode") {
	case models.ModeCAS:
		var body models.CASWrite
		if !decode(w, r, &body) {
			return
		}
		rec, err := c.writes.CAS(ctx, key, body)
		if err != nil {
			writeServiceError(w, err)
			return
		}
		writeJSON(w, http.StatusOK, rec)

	case models.ModeReplicate:
		var body models.Record
		if !decode(w, r, &body) {
			return
		}
		writeResult(w, c.writes.Replicate(ctx, key, body))

	case models.ModeRepair:
		var body models.RepairWrite
		if !decode(w, r, &body) {
			return
		}
		writeResult(w, c.writes.Repair(ctx, key, body))

	default:
		writeError(w, http.StatusBadRequest, "X-Write-Mode must be cas, replicate or repair")
	}
}

// Get handles GET /internal/data/{key}?raw=true.
func (c *DataController) Get(w http.ResponseWriter, r *http.Request) {
	raw := r.URL.Query().Get("raw") == "true"
	rec, err := c.reads.Get(r.Context(), r.PathValue("key"), raw)
	if err != nil {
		writeServiceError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, rec)
}

// decode reads the JSON body into dst, writing a 400 and returning false on failure.
func decode(w http.ResponseWriter, r *http.Request, dst any) bool {
	if err := json.NewDecoder(r.Body).Decode(dst); err != nil {
		writeError(w, http.StatusBadRequest, "invalid JSON body: "+err.Error())
		return false
	}
	return true
}
