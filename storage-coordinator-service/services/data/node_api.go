package data

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strconv"
	"time"

	"storage-coordinator-service/models"
)

const nodeTimeout = 3 * time.Second

// NodeAPI makes the Coordinator's HTTP calls to storage nodes. An error means the node could not
// be reached (or did not answer in time); an HTTP status from the node is not an error.
type NodeAPI struct {
	token  string
	http   *http.Client // single calls
	stream *http.Client // sync streams, which may run for minutes
}

func NewNodeAPI(token string) *NodeAPI {
	return &NodeAPI{
		token:  token,
		http:   &http.Client{Timeout: nodeTimeout},
		stream: &http.Client{Timeout: syncStreamTimeout},
	}
}

// NodeResponse is a storage node's answer, passed back to the caller unchanged.
type NodeResponse struct {
	Status int
	Body   []byte
}

// Get reads one record: GET {address}/internal/data/{key}.
func (a *NodeAPI) Get(ctx context.Context, address, key string) (NodeResponse, error) {
	return a.do(ctx, http.MethodGet, address+"/internal/data/"+url.PathEscape(key), nil, nil)
}

// Put writes one record: PUT {address}/internal/data/{key}, with X-Write-Mode (cas or
// replicate) and X-Term, which the node saves before the data.
func (a *NodeAPI) Put(ctx context.Context, address, key, mode string, term int64, body any) (NodeResponse, error) {
	headers := map[string]string{"X-Write-Mode": mode, "X-Term": strconv.FormatInt(term, 10)}
	return a.do(ctx, http.MethodPut, address+"/internal/data/"+url.PathEscape(key), body, headers)
}

// Query runs a filter on one node: POST {address}/internal/query. The node answers a JSON array.
func (a *NodeAPI) Query(ctx context.Context, address string, q models.QueryRequest) (NodeResponse, error) {
	return a.do(ctx, http.MethodPost, address+"/internal/query", q, nil)
}

// PushTerm tells a node its shard's current term: POST {address}/internal/admin/term.
func (a *NodeAPI) PushTerm(ctx context.Context, address string, term int64) error {
	return a.post(ctx, address+"/internal/admin/term", map[string]int64{"term": term})
}

// post sends a JSON body and treats anything but 200 as an error.
func (a *NodeAPI) post(ctx context.Context, target string, body any) error {
	resp, err := a.do(ctx, http.MethodPost, target, body, nil)
	if err != nil {
		return err
	}
	if resp.Status != http.StatusOK {
		return fmt.Errorf("%s: status %d: %s", target, resp.Status, resp.Body)
	}
	return nil
}

func (a *NodeAPI) do(ctx context.Context, method, target string, body any, headers map[string]string) (NodeResponse, error) {
	var reader io.Reader
	if body != nil {
		payload, err := json.Marshal(body)
		if err != nil {
			return NodeResponse{}, err
		}
		reader = bytes.NewReader(payload)
	}
	req, err := http.NewRequestWithContext(ctx, method, target, reader)
	if err != nil {
		return NodeResponse{}, err
	}
	req.Header.Set("X-Internal-Token", a.token)
	for k, v := range headers {
		req.Header.Set(k, v)
	}
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}

	resp, err := a.http.Do(req)
	if err != nil {
		return NodeResponse{}, err
	}
	defer resp.Body.Close()
	data, err := io.ReadAll(resp.Body)
	if err != nil {
		return NodeResponse{}, err
	}
	return NodeResponse{Status: resp.StatusCode, Body: data}, nil
}
