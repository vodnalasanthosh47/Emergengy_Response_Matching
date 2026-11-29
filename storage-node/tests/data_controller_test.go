package tests

import (
	"net/http"
	"testing"
)

const dataPath = "/internal/data/resource:tdr1v:abc"

func TestPutRejectsMissingWriteMode(t *testing.T) {
	rec := call(t, http.MethodPut, dataPath, `{}`, nil)
	expectError(t, rec, http.StatusBadRequest)
}

func TestPutRejectsUnknownWriteMode(t *testing.T) {
	rec := call(t, http.MethodPut, dataPath, `{}`, map[string]string{"X-Write-Mode": "upsert"})
	expectError(t, rec, http.StatusBadRequest)
}

func TestPutRejectsInvalidJSON(t *testing.T) {
	for _, mode := range []string{"cas", "replicate", "repair"} {
		t.Run(mode, func(t *testing.T) {
			rec := call(t, http.MethodPut, dataPath, `{"value":`, map[string]string{"X-Write-Mode": mode})
			expectError(t, rec, http.StatusBadRequest)
		})
	}
}

func TestPutRejectsWrongFieldTypes(t *testing.T) {
	body := `{"value": {}, "expectedVersion": "three"}`
	rec := call(t, http.MethodPut, dataPath, body, map[string]string{"X-Write-Mode": "cas"})
	expectError(t, rec, http.StatusBadRequest)
}

func TestPutRejectsEmptyBody(t *testing.T) {
	rec := call(t, http.MethodPut, dataPath, "", map[string]string{"X-Write-Mode": "cas"})
	expectError(t, rec, http.StatusBadRequest)
}
