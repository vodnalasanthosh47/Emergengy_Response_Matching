package data

import (
	"bufio"
	"context"
	"fmt"
	"net/http"
	"net/url"
	"time"

	"storage-coordinator-service/models"
)

const (
	syncStreamTimeout = 10 * time.Minute // a whole stream; single calls use nodeTimeout
	maxStreamLine     = 16 << 20         // one record per line, up to 16 MB
)

// GetRaw reads one record including tombstones: GET {address}/internal/data/{key}?raw=true.
func (a *NodeAPI) GetRaw(ctx context.Context, address, key string) (NodeResponse, error) {
	return a.do(ctx, http.MethodGet, address+"/internal/data/"+url.PathEscape(key)+"?raw=true", nil, nil)
}

// SetSyncState starts or finishes a recovery sync on a node.
func (a *NodeAPI) SetSyncState(ctx context.Context, address string, req models.SyncStateRequest) error {
	return a.post(ctx, address+"/internal/admin/sync-state", req)
}

// Stream reads GET {address}/internal/sync, one JSON record (or {key, version} with keysOnly)
// per line, calling fn for each. A zero since means "everything". A stream the node cut short
// (it drops the connection on error) returns an error, so a sync never mistakes it for done.
func (a *NodeAPI) Stream(ctx context.Context, address string, since time.Time, keysOnly bool, fn func(line []byte) error) error {
	q := url.Values{}
	if !since.IsZero() {
		q.Set("since", since.UTC().Format(time.RFC3339Nano))
	}
	if keysOnly {
		q.Set("keysOnly", "true")
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, address+"/internal/sync?"+q.Encode(), nil)
	if err != nil {
		return err
	}
	req.Header.Set("X-Internal-Token", a.token)

	resp, err := a.stream.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return fmt.Errorf("sync stream: status %d", resp.StatusCode)
	}

	sc := bufio.NewScanner(resp.Body)
	sc.Buffer(make([]byte, 64<<10), maxStreamLine)
	for sc.Scan() {
		if err := fn(sc.Bytes()); err != nil {
			return err
		}
	}
	return sc.Err()
}
