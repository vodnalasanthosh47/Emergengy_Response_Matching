package services

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
)

// errUnknownNode means the Coordinator has no record of this node (e.g. it restarted), so the
// node must register again.
var errUnknownNode = errors.New("coordinator does not know this node")

// postToCoordinator sends body as JSON to the Coordinator's API at path, with X-Internal-Token.
func (s *MembershipService) postToCoordinator(ctx context.Context, path string, body any) error {
	payload, err := json.Marshal(body)
	if err != nil {
		return err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, s.cfg.CoordinatorURL+path, bytes.NewReader(payload))
	if err != nil {
		return err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("X-Internal-Token", s.cfg.InternalToken)

	resp, err := s.http.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()

	switch {
	case resp.StatusCode == http.StatusNotFound:
		return errUnknownNode
	case resp.StatusCode >= 300:
		return fmt.Errorf("coordinator %s: status %d", path, resp.StatusCode)
	}
	return nil
}
