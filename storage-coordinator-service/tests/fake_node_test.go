package tests

import (
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"sort"
	"strconv"
	"sync"
	"testing"
	"time"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/cluster"
	"storage-coordinator-service/services/data"
)

// fakeNode is a pretend storage node: an HTTP server holding records in a map. It does the same
// version checks as a real node (cas, replicate, repair), streams changes for recovery sync, and
// records every write and sync-state call it receives.
type fakeNode struct {
	*httptest.Server
	mu          sync.Mutex
	records     map[string]fakeRecord
	writes      []fakeWrite
	syncActions []models.SyncStateRequest
	readStatus  int  // if set, every read answers this status
	putStatus   int  // if set, every write answers this status
	syncStatus  int  // if set, sync-state calls answer this status
	streamBreak bool // if set, sync streams drop the connection after one line
	termFails   bool // if set, term pushes answer 500
	queries     []models.QueryRequest
	terms       chan int64 // terms pushed to /internal/admin/term
}

type fakeRecord struct {
	version   int64
	updatedAt time.Time
	body      string
}

type fakeWrite struct {
	key  string
	mode string
	term int64
	body string
}

func newFakeNode(t *testing.T) *fakeNode {
	f := &fakeNode{records: map[string]fakeRecord{}, terms: make(chan int64, 10)}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /internal/data/{key}", f.get)
	mux.HandleFunc("PUT /internal/data/{key}", f.put)
	mux.HandleFunc("GET /internal/sync", f.stream)
	mux.HandleFunc("POST /internal/query", f.query)
	mux.HandleFunc("POST /internal/admin/term", f.term)
	mux.HandleFunc("POST /internal/admin/sync-state", f.syncState)
	f.Server = httptest.NewServer(requireToken(mux))
	t.Cleanup(f.Close)
	return f
}

// store puts a record straight into the node (version 1).
func (f *fakeNode) store(key, body string) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.records[key] = fakeRecord{version: 1, body: body}
}

// storeAt puts a record with a given version and updatedAt straight into the node.
func (f *fakeNode) storeAt(key string, version int64, at time.Time) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.records[key] = fakeRecord{version: version, updatedAt: at, body: recordJSON(key, version, at)}
}

func recordJSON(key string, version int64, at time.Time) string {
	b, _ := json.Marshal(map[string]any{"key": key, "version": version, "updatedAt": at})
	return string(b)
}

// version returns a record's version, or 0 if the node does not have it.
func (f *fakeNode) version(key string) int64 {
	f.mu.Lock()
	defer f.mu.Unlock()
	return f.records[key].version
}

// set changes one of the node's behaviour fields safely.
func (f *fakeNode) set(change func(f *fakeNode)) {
	f.mu.Lock()
	defer f.mu.Unlock()
	change(f)
}

func (f *fakeNode) received() []fakeWrite {
	f.mu.Lock()
	defer f.mu.Unlock()
	return append([]fakeWrite(nil), f.writes...)
}

func (f *fakeNode) actions() []models.SyncStateRequest {
	f.mu.Lock()
	defer f.mu.Unlock()
	return append([]models.SyncStateRequest(nil), f.syncActions...)
}

func (f *fakeNode) get(w http.ResponseWriter, r *http.Request) {
	f.mu.Lock()
	defer f.mu.Unlock()

	rec, ok := f.records[r.PathValue("key")]
	switch {
	case f.readStatus != 0:
		w.WriteHeader(f.readStatus)
	case !ok:
		w.WriteHeader(http.StatusNotFound)
		_, _ = w.Write([]byte(`{"error":"not found"}`))
	default:
		_, _ = w.Write([]byte(rec.body))
	}
}

func (f *fakeNode) put(w http.ResponseWriter, r *http.Request) {
	f.mu.Lock()
	defer f.mu.Unlock()

	if f.putStatus != 0 {
		w.WriteHeader(f.putStatus)
		return
	}
	key, mode := r.PathValue("key"), r.Header.Get("X-Write-Mode")
	term, _ := strconv.ParseInt(r.Header.Get("X-Term"), 10, 64)
	var raw json.RawMessage
	_ = json.NewDecoder(r.Body).Decode(&raw)
	f.writes = append(f.writes, fakeWrite{key: key, mode: mode, term: term, body: string(raw)})

	switch mode {
	case "replicate":
		f.replicate(key, raw)
		_, _ = w.Write([]byte(`{"ok":true}`))
	case "repair":
		f.repair(key, raw)
		_, _ = w.Write([]byte(`{"ok":true}`))
	default:
		f.cas(w, key, raw)
	}
}

// replicate stores the primary's copy unless this node already has a newer version.
func (f *fakeNode) replicate(key string, raw []byte) {
	var doc struct {
		Version   int64
		UpdatedAt time.Time
	}
	_ = json.Unmarshal(raw, &doc)
	if doc.Version >= f.records[key].version {
		f.records[key] = fakeRecord{version: doc.Version, updatedAt: doc.UpdatedAt, body: string(raw)}
	}
}

// repair applies the fix only at the expected version; a null doc deletes the record. Unlike
// replicate, it may go back to a lower version: the primary's copy wins.
func (f *fakeNode) repair(key string, raw []byte) {
	var fix models.RepairWrite
	_ = json.Unmarshal(raw, &fix)
	if f.records[key].version != fix.ExpectedVersion {
		return
	}
	if string(fix.Doc) == "null" || fix.Doc == nil {
		delete(f.records, key)
		return
	}
	delete(f.records, key)
	f.replicate(key, fix.Doc)
}

func (f *fakeNode) cas(w http.ResponseWriter, key string, raw []byte) {
	var req struct {
		Value           map[string]any
		ExpectedVersion int64
		Deleted         bool
	}
	_ = json.Unmarshal(raw, &req)
	if req.ExpectedVersion != f.records[key].version {
		w.WriteHeader(http.StatusConflict)
		_, _ = w.Write([]byte(`{"error":"conflict"}`))
		return
	}
	doc, _ := json.Marshal(map[string]any{"key": key, "value": req.Value,
		"version": req.ExpectedVersion + 1, "deleted": req.Deleted})
	f.records[key] = fakeRecord{version: req.ExpectedVersion + 1, updatedAt: time.Now(), body: string(doc)}
	_, _ = w.Write(doc)
}

// stream answers GET /internal/sync: records changed since `since`, oldest first, as NDJSON.
func (f *fakeNode) stream(w http.ResponseWriter, r *http.Request) {
	f.mu.Lock()
	var since time.Time
	if s := r.URL.Query().Get("since"); s != "" {
		since, _ = time.Parse(time.RFC3339Nano, s)
	}
	keysOnly := r.URL.Query().Get("keysOnly") == "true"
	var keys []string
	for k, rec := range f.records {
		if !rec.updatedAt.Before(since) {
			keys = append(keys, k)
		}
	}
	sort.Slice(keys, func(i, j int) bool { return f.records[keys[i]].updatedAt.Before(f.records[keys[j]].updatedAt) })
	var lines []string
	for _, k := range keys {
		if keysOnly {
			b, _ := json.Marshal(models.SyncKey{Key: k, Version: f.records[k].version})
			lines = append(lines, string(b))
		} else {
			lines = append(lines, f.records[k].body)
		}
	}
	broken := f.streamBreak
	f.mu.Unlock() // the Coordinator writes to this node while reading the stream

	for i, line := range lines {
		if broken && i == 1 {
			panic(http.ErrAbortHandler) // like a real node whose stream fails halfway
		}
		_, _ = w.Write([]byte(line + "\n"))
		w.(http.Flusher).Flush()
	}
}

// query ignores the filter and returns every record (up to limit), sorted by key. A filter
// with the key "bad" is rejected with 400, like a real node's filter validation.
func (f *fakeNode) query(w http.ResponseWriter, r *http.Request) {
	f.mu.Lock()
	defer f.mu.Unlock()

	var q models.QueryRequest
	_ = json.NewDecoder(r.Body).Decode(&q)
	f.queries = append(f.queries, q)
	if _, bad := q.Filter["bad"]; bad {
		w.WriteHeader(http.StatusBadRequest)
		_, _ = w.Write([]byte(`{"error":"bad filter"}`))
		return
	}
	keys := make([]string, 0, len(f.records))
	for k := range f.records {
		keys = append(keys, k)
	}
	sort.Strings(keys)
	docs := []json.RawMessage{}
	for _, k := range keys {
		if int64(len(docs)) == q.Limit {
			break
		}
		docs = append(docs, json.RawMessage(f.records[k].body))
	}
	_ = json.NewEncoder(w).Encode(docs)
}

func (f *fakeNode) asked() []models.QueryRequest {
	f.mu.Lock()
	defer f.mu.Unlock()
	return append([]models.QueryRequest(nil), f.queries...)
}

func (f *fakeNode) syncState(w http.ResponseWriter, r *http.Request) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.syncStatus != 0 {
		w.WriteHeader(f.syncStatus)
		return
	}
	var req models.SyncStateRequest
	_ = json.NewDecoder(r.Body).Decode(&req)
	f.syncActions = append(f.syncActions, req)
	_, _ = w.Write([]byte(`{"ok":true}`))
}

func (f *fakeNode) term(w http.ResponseWriter, r *http.Request) {
	f.mu.Lock()
	fails := f.termFails
	f.mu.Unlock()
	if fails {
		w.WriteHeader(http.StatusInternalServerError)
		return
	}
	var body struct{ Term int64 }
	_ = json.NewDecoder(r.Body).Decode(&body)
	f.terms <- body.Term
	w.WriteHeader(http.StatusOK)
}

// requireToken makes the fake node insist on the Coordinator's token, like a real one.
func requireToken(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("X-Internal-Token") != testToken {
			w.WriteHeader(http.StatusUnauthorized)
			return
		}
		next.ServeHTTP(w, r)
	})
}

// registerAt adds a node whose address is a fake node's URL.
func registerAt(t *testing.T, c *cluster.Cluster, nodeID string, shardID int, term int64, f *fakeNode) {
	t.Helper()
	registerAddr(t, c, nodeID, shardID, term, f.URL)
}

// keyInShard finds a key that ShardFor routes to the given shard.
func keyInShard(t *testing.T, shardID int) string {
	t.Helper()
	for i := range 1000 {
		key := fmt.Sprintf("request:%08x:id-%d", i, i)
		if s, _ := data.ShardFor(key, 3); s == shardID {
			return key
		}
	}
	t.Fatalf("no key found for shard %d", shardID)
	return ""
}
