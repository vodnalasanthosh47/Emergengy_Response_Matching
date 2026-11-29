package tests

import (
	"errors"
	"testing"
	"time"

	"go.mongodb.org/mongo-driver/v2/bson"

	"storage-node/services"
)

func TestBuildFilterAccepts(t *testing.T) {
	got, err := services.BuildFilter(map[string]any{
		"indexes.collection": "resource",
		"indexes.status":     map[string]any{"$in": []any{"AVAILABLE", "LOW"}},
		"updatedAt":          map[string]any{"$gte": "2026-11-18T10:00:00Z"},
	})
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if got["indexes.collection"] != "resource" {
		t.Errorf("equality not kept: %v", got["indexes.collection"])
	}
	since := got["updatedAt"].(bson.M)["$gte"]
	if want := time.Date(2026, 11, 18, 10, 0, 0, 0, time.UTC); !since.(time.Time).Equal(want) {
		t.Errorf("updatedAt not parsed: %v", since)
	}
}

func TestBuildFilterRejects(t *testing.T) {
	cases := map[string]map[string]any{
		"value field":      {"value.name": "x"},
		"deleted field":    {"deleted": true},
		"nested index":     {"indexes.a.b": "x"},
		"empty index name": {"indexes.": "x"},
		"operator in name": {"indexes.$where": "x"},
		"unknown operator": {"indexes.status": map[string]any{"$ne": "x"}},
		"$in not a list":   {"indexes.status": map[string]any{"$in": "x"}},
		"object value":     {"indexes.status": map[string]any{"$gt": map[string]any{}}},
		"bad timestamp":    {"updatedAt": map[string]any{"$gt": "yesterday"}},
		"top-level $or":    {"$or": []any{}},
	}
	for name, filter := range cases {
		if _, err := services.BuildFilter(filter); !errors.Is(err, services.ErrBadFilter) {
			t.Errorf("%s: expected services.ErrBadFilter, got %v", name, err)
		}
	}
}

func TestBuildFilterEmptyMatchesAll(t *testing.T) {
	got, err := services.BuildFilter(map[string]any{})
	if err != nil || len(got) != 0 {
		t.Errorf("got %v, %v", got, err)
	}
	if got, err := services.BuildFilter(nil); err != nil || len(got) != 0 {
		t.Errorf("nil filter: got %v, %v", got, err)
	}
}

func TestBuildFilterScalarTypes(t *testing.T) {
	got, err := services.BuildFilter(map[string]any{
		"indexes.quantity":       map[string]any{"$gte": 5.0, "$lt": 10.0},
		"indexes.releasePending": true,
		"indexes.type":           map[string]any{"$in": []any{"WATER", 1.0, false}},
	})
	if err != nil {
		t.Fatal(err)
	}
	if r := got["indexes.quantity"].(bson.M); r["$gte"] != 5.0 || r["$lt"] != 10.0 {
		t.Errorf("range lost: %v", r)
	}
	if got["indexes.releasePending"] != true {
		t.Errorf("boolean lost: %v", got["indexes.releasePending"])
	}
	if in := got["indexes.type"].(bson.M)["$in"].([]any); len(in) != 3 {
		t.Errorf("$in lost items: %v", in)
	}
}

func TestBuildFilterUpdatedAtEquality(t *testing.T) {
	got, err := services.BuildFilter(map[string]any{"updatedAt": "2026-11-18T10:00:00.123Z"})
	if err != nil {
		t.Fatal(err)
	}
	if ts, ok := got["updatedAt"].(time.Time); !ok || ts.Nanosecond() != 123_000_000 {
		t.Errorf("milliseconds lost: %v", got["updatedAt"])
	}
}

func TestBuildFilterEmptyInList(t *testing.T) {
	got, err := services.BuildFilter(map[string]any{"indexes.status": map[string]any{"$in": []any{}}})
	if err != nil {
		t.Fatal(err)
	}
	if in := got["indexes.status"].(bson.M)["$in"].([]any); len(in) != 0 {
		t.Errorf("got %v", in)
	}
}
