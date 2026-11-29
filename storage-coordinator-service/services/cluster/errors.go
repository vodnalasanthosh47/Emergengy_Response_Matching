package cluster

import "errors"

var (
	ErrBadRequest  = errors.New("bad request")
	ErrUnknownNode = errors.New("unknown or down node") // the node must register again
	ErrConflict    = errors.New("conflict")
	ErrUnavailable = errors.New("shard unavailable") // no node can serve it right now; retry later
)
