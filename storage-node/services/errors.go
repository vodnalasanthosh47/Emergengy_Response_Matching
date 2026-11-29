// Package services holds the storage node's rules: write modes, terms, sync. Controllers call
// these; these call the repository.
package services

import "errors"

var (
	ErrNotFound   = errors.New("not found")
	ErrConflict   = errors.New("version conflict") // expectedVersion did not match
	ErrBadRequest = errors.New("bad request")
)
