package tests

import (
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"storage-coordinator-service/config"
	"storage-coordinator-service/controllers"
	"storage-coordinator-service/models"
	"storage-coordinator-service/services/cluster"
	"storage-coordinator-service/services/data"
	"storage-coordinator-service/services/router"
)

const testToken = "secret"

// fakeClock is a clock tests move forward by hand.
type fakeClock struct{ t time.Time }

func (c *fakeClock) Now() time.Time          { return c.t }
func (c *fakeClock) Advance(d time.Duration) { c.t = c.t.Add(d) }

func newClock() *fakeClock {
	return &fakeClock{t: time.Date(2026, 11, 18, 12, 0, 0, 0, time.UTC)}
}

func testConfig() config.Config {
	return config.Config{
		InternalToken: testToken, ShardCount: 3, NodesPerShard: 2,
		HeartbeatInterval: 2 * time.Second, MissedHeartbeats: 3, ElectionTimeout: 60 * time.Second,
	}
}

// memStore is an in-memory StateStore that remembers the last save.
type memStore struct {
	saved   models.SavedState
	saves   int
	saveErr error
}

func (m *memStore) Load() (models.SavedState, error) { return m.saved, nil }

func (m *memStore) Save(s models.SavedState) error {
	if m.saveErr != nil {
		return m.saveErr
	}
	m.saved = s
	m.saves++
	return nil
}

// shard returns what was last saved for one shard.
func (m *memStore) shard(id int) models.SavedShard {
	for _, s := range m.saved.Shards {
		if s.ID == id {
			return s
		}
	}
	return models.SavedShard{ID: id}
}

func newTestCluster(clock *fakeClock) *cluster.Cluster {
	return newClusterWithStore(clock, &memStore{})
}

func newClusterWithStore(clock *fakeClock, store *memStore) *cluster.Cluster {
	c, err := cluster.New(testConfig(), clock.Now, store)
	if err != nil {
		panic(err)
	}
	return c
}

func newTestServer(c *cluster.Cluster) http.Handler {
	return router.New(testToken, router.Handlers{
		Membership: controllers.NewMembershipController(c),
		Cluster:    controllers.NewClusterController(c),
		Admin:      controllers.NewAdminController(c),
		Data: controllers.NewDataController(
			data.NewReadService(c, data.NewNodeAPI(testToken), 3),
			data.NewWriteService(c, data.NewNodeAPI(testToken), 3),
		),
		Query: controllers.NewQueryController(data.NewQueryService(c, data.NewNodeAPI(testToken), 3)),
	})
}

// register adds a node to a shard with the given term, failing the test on error.
func register(t *testing.T, c *cluster.Cluster, nodeID string, shardID int, term int64) {
	t.Helper()
	registerAddr(t, c, nodeID, shardID, term, "http://"+nodeID+":8081")
}

func registerAddr(t *testing.T, c *cluster.Cluster, nodeID string, shardID int, term int64, address string) {
	t.Helper()
	if _, err := c.Register(models.RegisterRequest{NodeID: nodeID, ShardID: shardID,
		Address: address, Term: term}); err != nil {
		t.Fatal(err)
	}
}

// heartbeat keeps a node alive, reporting the term it holds.
func heartbeat(t *testing.T, c *cluster.Cluster, nodeID string, term int64) {
	t.Helper()
	if _, err := c.Heartbeat(models.HeartbeatRequest{NodeID: nodeID, Term: term}); err != nil {
		t.Fatalf("heartbeat %s: %v", nodeID, err)
	}
}

func node(t *testing.T, c *cluster.Cluster, id string) models.Node {
	t.Helper()
	for _, n := range c.View().Nodes {
		if n.ID == id {
			return n
		}
	}
	t.Fatalf("node %s not found", id)
	return models.Node{}
}

func shard(c *cluster.Cluster, id int) models.Shard {
	return c.View().Shards[id]
}

// call sends one authenticated request and returns the recorded response.
func call(t *testing.T, h http.Handler, method, path, body string) *httptest.ResponseRecorder {
	t.Helper()
	var reader io.Reader
	if body != "" {
		reader = strings.NewReader(body)
	}
	req := httptest.NewRequest(method, path, reader)
	req.Header.Set("X-Internal-Token", testToken)
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, req)
	return rec
}
