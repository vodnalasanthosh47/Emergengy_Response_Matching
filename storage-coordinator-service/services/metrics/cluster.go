package metrics

import (
	"strconv"

	"github.com/prometheus/client_golang/prometheus"

	"storage-coordinator-service/models"
)

// ClusterView is what the collector reads on every scrape: the Coordinator's current view.
type ClusterView interface {
	View() models.ClusterView
}

var (
	hasPrimary = prometheus.NewDesc("relieflink_shard_has_primary",
		"1 if the shard has a primary and can take writes, 0 if not.", []string{"shard"}, nil)
	term = prometheus.NewDesc("relieflink_shard_term",
		"The shard's term: it goes up on every failover or lost replica.", []string{"shard"}, nil)
	electionOpen = prometheus.NewDesc("relieflink_shard_election_open",
		"1 while the shard waits for an election, 0 otherwise.", []string{"shard"}, nil)
	electionBlocked = prometheus.NewDesc("relieflink_shard_election_blocked",
		"1 while every live node is behind the last acknowledged write, so no one can win.", []string{"shard"}, nil)
	nodes = prometheus.NewDesc("relieflink_storage_nodes",
		"Storage nodes by shard and state (PENDING, SYNCING, ACTIVE, DOWN).", []string{"shard", "state"}, nil)
	primary = prometheus.NewDesc("relieflink_storage_node_is_primary",
		"1 for the node that is its shard's primary.", []string{"shard", "node"}, nil)
)

// RegisterCluster reports the cluster's state at every scrape. Nothing is stored between
// scrapes, so the numbers can never drift from the Coordinator's own view.
func RegisterCluster(view ClusterView) {
	prometheus.MustRegister(clusterCollector{view})
}

type clusterCollector struct{ view ClusterView }

func (c clusterCollector) Describe(ch chan<- *prometheus.Desc) {
	for _, d := range []*prometheus.Desc{hasPrimary, term, electionOpen, electionBlocked, nodes, primary} {
		ch <- d
	}
}

func (c clusterCollector) Collect(ch chan<- prometheus.Metric) {
	v := c.view.View()
	for _, s := range v.Shards {
		shard := strconv.Itoa(s.ID)
		ch <- prometheus.MustNewConstMetric(hasPrimary, prometheus.GaugeValue, flag(s.Primary != ""), shard)
		ch <- prometheus.MustNewConstMetric(term, prometheus.GaugeValue, float64(s.Term), shard)
		ch <- prometheus.MustNewConstMetric(electionOpen, prometheus.GaugeValue, flag(s.Election != nil), shard)
		blocked := s.Election != nil && s.Election.BlockedOnTerm != nil
		ch <- prometheus.MustNewConstMetric(electionBlocked, prometheus.GaugeValue, flag(blocked), shard)
	}
	primaryOf := map[int]string{}
	for _, s := range v.Shards {
		primaryOf[s.ID] = s.Primary
	}
	counts := map[[2]string]int{}
	for _, n := range v.Nodes {
		shard := strconv.Itoa(n.ShardID)
		counts[[2]string{shard, string(n.State)}]++
		ch <- prometheus.MustNewConstMetric(primary, prometheus.GaugeValue, flag(primaryOf[n.ShardID] == n.ID), shard, n.ID)
	}
	for _, s := range v.Shards {
		shard := strconv.Itoa(s.ID)
		for _, st := range []models.State{models.StatePending, models.StateSyncing, models.StateActive, models.StateDown} {
			ch <- prometheus.MustNewConstMetric(nodes, prometheus.GaugeValue, float64(counts[[2]string{shard, string(st)}]), shard, string(st))
		}
	}
}

func flag(b bool) float64 {
	if b {
		return 1
	}
	return 0
}
