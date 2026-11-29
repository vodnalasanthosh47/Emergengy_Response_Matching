package tests

import (
	"encoding/json"
	"fmt"
	"net/http"
	"testing"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/cluster"
	"storage-coordinator-service/services/data"
)

// threeShards has one fake primary per shard (storage-0-a, storage-1-a, storage-2-a), each
// holding one record, except shards listed in skip, which get no primary.
type threeShards struct {
	c     *cluster.Cluster
	nodes []*fakeNode
	h     http.Handler
}

func newThreeShards(t *testing.T, skip ...int) *threeShards {
	t.Helper()
	z := &threeShards{c: newTestCluster(newClock())}
	for sid := range 3 {
		f := newFakeNode(t)
		f.store(fmt.Sprintf("rec-%d", sid), fmt.Sprintf(`{"shard":%d}`, sid))
		z.nodes = append(z.nodes, f)
		if contains(skip, sid) {
			continue
		}
		registerAt(t, z.c, fmt.Sprintf("storage-%d-a", sid), sid, 0, f)
		if _, err := z.c.ForceElect(sid); err != nil {
			t.Fatal(err)
		}
	}
	z.h = newTestServer(z.c)
	return z
}

func contains(list []int, v int) bool {
	for _, x := range list {
		if x == v {
			return true
		}
	}
	return false
}

func (z *threeShards) query(t *testing.T, body string) (int, models.QueryResponse) {
	t.Helper()
	rec := call(t, z.h, http.MethodPost, "/internal/query", body)
	var resp models.QueryResponse
	_ = json.Unmarshal(rec.Body.Bytes(), &resp)
	return rec.Code, resp
}

// cellInShard finds a homeCell token whose resources live on the given shard.
func cellInShard(t *testing.T, shardID int) string {
	t.Helper()
	for i := range 1000 {
		cell := fmt.Sprintf("cell%d", i)
		if s, _ := data.ShardFor("resource:"+cell+":x", 3); s == shardID {
			return cell
		}
	}
	t.Fatalf("no cell for shard %d", shardID)
	return ""
}

func TestQueryAsksEveryShard(t *testing.T) {
	z := newThreeShards(t)
	code, resp := z.query(t, `{"filter":{"indexes.type":"water"},"limit":10}`)
	if code != http.StatusOK || len(resp.Docs) != 3 || resp.Partial || resp.Truncated {
		t.Errorf("got %d %+v", code, resp)
	}
}

// Shard 1 has no primary (say, mid-election): the other shards still answer, flagged partial.
func TestQueryIsPartialWhenShardUnavailable(t *testing.T) {
	z := newThreeShards(t, 1)
	code, resp := z.query(t, `{"filter":{},"limit":10}`)
	if code != http.StatusOK || len(resp.Docs) != 2 || !resp.Partial {
		t.Errorf("got %d %+v", code, resp)
	}
}

// A primary that cannot be reached is marked DOWN and its shard counts as missing.
func TestQueryMarksUnreachableNodeDown(t *testing.T) {
	z := newThreeShards(t)
	z.nodes[2].Close()

	_, resp := z.query(t, `{"filter":{},"limit":10}`)
	if !resp.Partial || len(resp.Docs) != 2 {
		t.Errorf("got %+v", resp)
	}
	if n := node(t, z.c, "storage-2-a"); n.State != models.StateDown {
		t.Errorf("node: %+v", n)
	}
}

// The limit is per shard: a shard that returns exactly limit docs may have more.
func TestQueryTruncated(t *testing.T) {
	z := newThreeShards(t)
	z.nodes[0].store("rec-0b", `{"shard":0}`)

	_, resp := z.query(t, `{"filter":{},"limit":1}`)
	if !resp.Truncated || len(resp.Docs) != 3 {
		t.Errorf("got %+v", resp)
	}
}

// Same defaults as the storage node: 0 → 100, above 1000 → 1000.
func TestQueryLimitDefaults(t *testing.T) {
	z := newThreeShards(t)
	z.query(t, `{"filter":{}}`)
	z.query(t, `{"filter":{},"limit":5000}`)
	asked := z.nodes[0].asked()
	if len(asked) != 2 || asked[0].Limit != 100 || asked[1].Limit != 1000 {
		t.Errorf("node was asked %+v", asked)
	}
}

// A filter pinning homeCell only reaches the shards that own those cells.
func TestQueryPinnedToHomeCellShards(t *testing.T) {
	cases := []struct {
		name   string
		filter string
		want   []int // shards that must be asked
	}{
		{"one cell", fmt.Sprintf(`{"indexes.homeCell":%q}`, cellInShard(t, 2)), []int{2}},
		{"$in two cells", fmt.Sprintf(`{"indexes.homeCell":{"$in":[%q,%q]}}`, cellInShard(t, 0), cellInShard(t, 2)), []int{0, 2}},
		{"other operator", `{"indexes.homeCell":{"$gt":"a"}}`, []int{0, 1, 2}},
		{"no homeCell", `{"indexes.geoCell":"tdr1w"}`, []int{0, 1, 2}},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			z := newThreeShards(t)
			code, resp := z.query(t, `{"filter":`+tc.filter+`,"limit":10}`)
			if code != http.StatusOK || len(resp.Docs) != len(tc.want) {
				t.Errorf("got %d %+v", code, resp)
			}
			for sid, f := range z.nodes {
				if asked := len(f.asked()) > 0; asked != contains(tc.want, sid) {
					t.Errorf("shard %d asked = %v", sid, asked)
				}
			}
		})
	}
}

func TestQueryBadFilterIs400(t *testing.T) {
	z := newThreeShards(t)
	if code, _ := z.query(t, `{"filter":{"bad":1}}`); code != http.StatusBadRequest {
		t.Errorf("got %d", code)
	}
	if code, _ := z.query(t, `not json`); code != http.StatusBadRequest {
		t.Errorf("invalid JSON: got %d", code)
	}
}

// No shard answers at all: still 200, with no docs and partial set, so callers can decide.
func TestQueryWithNoShardsUp(t *testing.T) {
	z := newThreeShards(t, 0, 1, 2)
	code, resp := z.query(t, `{"filter":{}}`)
	if code != http.StatusOK || !resp.Partial || resp.Docs == nil || len(resp.Docs) != 0 {
		t.Errorf("got %d %+v", code, resp)
	}
}
