package tests

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"storage-coordinator-service/models"
	"storage-coordinator-service/services/metrics"
)

type fixedView struct{ view models.ClusterView }

func (f fixedView) View() models.ClusterView { return f.view }

func scrape(t *testing.T) string {
	t.Helper()
	rec := httptest.NewRecorder()
	metrics.Handler().ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/metrics", nil))
	return rec.Body.String()
}

func TestMetricsLabelRequestsByRouteNotKey(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /internal/data/{key}", func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusNotFound)
	})
	h := metrics.Instrument(mux)
	h.ServeHTTP(httptest.NewRecorder(), httptest.NewRequest(http.MethodGet, "/internal/data/request:abc:1", nil))

	body := scrape(t)
	want := `relieflink_http_requests_total{code="404",method="GET",route="GET /internal/data/{key}"}`
	if !strings.Contains(body, want) {
		t.Errorf("missing %s", want)
	}
	if strings.Contains(body, "request:abc:1") {
		t.Error("a record key became a label value")
	}
}

func TestMetricsReportTheClusterView(t *testing.T) {
	blocked := int64(4)
	metrics.RegisterCluster(fixedView{models.ClusterView{
		Shards: []models.Shard{
			{ID: 0, Primary: "s0-a", Term: 3},
			{ID: 1, Term: 5, Election: &models.Election{BlockedOnTerm: &blocked}},
		},
		Nodes: []models.Node{
			{ID: "s0-a", ShardID: 0, State: models.StateActive},
			{ID: "s0-b", ShardID: 0, State: models.StateDown},
			{ID: "s1-a", ShardID: 1, State: models.StatePending},
		},
	}})

	body := scrape(t)
	for _, want := range []string{
		`relieflink_shard_has_primary{shard="0"} 1`,
		`relieflink_shard_has_primary{shard="1"} 0`,
		`relieflink_shard_term{shard="1"} 5`,
		`relieflink_shard_election_blocked{shard="1"} 1`,
		`relieflink_storage_nodes{shard="0",state="DOWN"} 1`,
		`relieflink_storage_nodes{shard="0",state="ACTIVE"} 1`,
		`relieflink_storage_node_is_primary{node="s0-a",shard="0"} 1`,
		`relieflink_storage_node_is_primary{node="s0-b",shard="0"} 0`,
	} {
		if !strings.Contains(body, want) {
			t.Errorf("missing %s", want)
		}
	}
}
