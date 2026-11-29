package models

// QueryRequest is the body of POST /internal/query.
//
// Filter keys are "indexes.<field>" or "updatedAt". A value is either a scalar (equality) or an
// object of operators: {"$in": [...]}, {"$gt": v}, {"$gte": v}, {"$lt": v}.
// updatedAt values are RFC 3339 timestamps.
type QueryRequest struct {
	Filter map[string]any `json:"filter"`
	Limit  int64          `json:"limit"`
}
