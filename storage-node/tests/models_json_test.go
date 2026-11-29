package tests

import (
	"encoding/json"
	"testing"
	"time"

	"storage-node/models"
)

// The Coordinator reads these JSON field names, so they are part of the API contract.

func TestRegistrationJSONIsFlat(t *testing.T) {
	upTo := time.Date(2026, 11, 18, 10, 0, 0, 0, time.UTC)
	reg := models.Registration{NodeID: "n1", ShardID: 1, Address: "http://n1:8081",
		Freshness: models.Freshness{Term: 4, ConsistentUpTo: &upTo}}

	got := toMap(t, reg)
	want := map[string]any{"nodeId": "n1", "shardId": 1.0, "address": "http://n1:8081",
		"term": 4.0, "consistentUpTo": "2026-11-18T10:00:00Z"}
	for k, v := range want {
		if got[k] != v {
			t.Errorf("%s: got %v, want %v", k, got[k], v)
		}
	}
	if _, nested := got["Freshness"]; nested {
		t.Error("Freshness must be flattened, not nested")
	}
}

func TestHeartbeatJSONNullConsistentUpTo(t *testing.T) {
	got := toMap(t, models.Heartbeat{NodeID: "n1", Freshness: models.Freshness{Term: 2}})
	if v, ok := got["consistentUpTo"]; !ok || v != nil {
		t.Errorf("an empty node must send consistentUpTo: null, got %v (present=%v)", v, ok)
	}
}

func TestRecordJSONFieldNames(t *testing.T) {
	rec := models.Record{Key: "k", Value: map[string]any{"a": 1}, Indexes: map[string]any{"collection": "x"},
		Version: 3, UpdatedAt: time.Now(), Deleted: true}
	got := toMap(t, rec)
	for _, k := range []string{"key", "value", "indexes", "version", "updatedAt", "deleted"} {
		if _, ok := got[k]; !ok {
			t.Errorf("missing field %q in %v", k, got)
		}
	}
}

func TestCASWriteDefaults(t *testing.T) {
	var w models.CASWrite
	if err := json.Unmarshal([]byte(`{"value": {"a": 1}}`), &w); err != nil {
		t.Fatal(err)
	}
	if w.ExpectedVersion != 0 || w.Deleted {
		t.Errorf("missing fields should mean create, not deleted: %+v", w)
	}
}

func TestRepairWriteNullDocMeansDelete(t *testing.T) {
	var w models.RepairWrite
	if err := json.Unmarshal([]byte(`{"doc": null, "expectedVersion": 5}`), &w); err != nil {
		t.Fatal(err)
	}
	if w.Doc != nil || w.ExpectedVersion != 5 {
		t.Errorf("got %+v", w)
	}
}

func toMap(t *testing.T, v any) map[string]any {
	t.Helper()
	raw, err := json.Marshal(v)
	if err != nil {
		t.Fatal(err)
	}
	var m map[string]any
	if err := json.Unmarshal(raw, &m); err != nil {
		t.Fatal(err)
	}
	return m
}
