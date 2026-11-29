package services

import (
	"errors"
	"fmt"
	"strings"
	"time"

	"go.mongodb.org/mongo-driver/v2/bson"
)

// ErrBadFilter is returned for any filter outside the small allowed language.
var ErrBadFilter = errors.New("invalid filter")

var allowedOps = map[string]bool{"$in": true, "$gt": true, "$gte": true, "$lt": true}

// BuildFilter turns a client filter into a Mongo filter, rejecting anything outside the allowed
// fields and operators. Callers can never reach `value`, `deleted` or Mongo operators like $where.
func BuildFilter(in map[string]any) (bson.M, error) {
	out := bson.M{}
	for field, cond := range in {
		if !allowedField(field) {
			return nil, fmt.Errorf("%w: field %q", ErrBadFilter, field)
		}
		v, err := buildCondition(field, cond)
		if err != nil {
			return nil, err
		}
		out[field] = v
	}
	return out, nil
}

func allowedField(field string) bool {
	if field == "updatedAt" {
		return true
	}
	name, ok := strings.CutPrefix(field, "indexes.")
	return ok && name != "" && !strings.ContainsAny(name, ".$")
}

// buildCondition handles one field: a plain scalar, or an object of allowed operators.
func buildCondition(field string, cond any) (any, error) {
	ops, isObject := cond.(map[string]any)
	if !isObject {
		return scalar(field, cond)
	}
	out := bson.M{}
	for op, v := range ops {
		if !allowedOps[op] {
			return nil, fmt.Errorf("%w: operator %q", ErrBadFilter, op)
		}
		var err error
		if op == "$in" {
			out[op], err = scalarList(field, v)
		} else {
			out[op], err = scalar(field, v)
		}
		if err != nil {
			return nil, err
		}
	}
	return out, nil
}

func scalarList(field string, v any) ([]any, error) {
	list, ok := v.([]any)
	if !ok {
		return nil, fmt.Errorf("%w: $in on %q needs a list", ErrBadFilter, field)
	}
	out := make([]any, len(list))
	for i, item := range list {
		s, err := scalar(field, item)
		if err != nil {
			return nil, err
		}
		out[i] = s
	}
	return out, nil
}

// scalar accepts strings, numbers and booleans. For updatedAt it parses the timestamp.
func scalar(field string, v any) (any, error) {
	if field == "updatedAt" {
		s, _ := v.(string)
		t, err := time.Parse(time.RFC3339Nano, s)
		if err != nil {
			return nil, fmt.Errorf("%w: updatedAt needs an RFC 3339 timestamp", ErrBadFilter)
		}
		return t, nil
	}
	switch v.(type) {
	case string, float64, bool:
		return v, nil
	}
	return nil, fmt.Errorf("%w: %q needs a string, number or boolean", ErrBadFilter, field)
}
