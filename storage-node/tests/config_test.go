package tests

import (
	"os"
	"testing"
	"time"

	"storage-node/config"
)

func TestConfigDefaults(t *testing.T) {
	for _, k := range []string{"PORT", "MONGO_URI", "SHARD_ID", "NODE_ADDRESS", "HEARTBEAT_INTERVAL", "TOMBSTONE_TTL"} {
		t.Setenv(k, "") // empty counts as unset
	}
	cfg := config.Load()

	hostname, _ := os.Hostname()
	checks := map[string][2]any{
		"Port":              {cfg.Port, "8081"},
		"MongoURI":          {cfg.MongoURI, "mongodb://localhost:27017"},
		"ShardID":           {cfg.ShardID, 0},
		"Address":           {cfg.Address, "http://localhost:8081"},
		"HeartbeatInterval": {cfg.HeartbeatInterval, 2 * time.Second},
		"TombstoneTTL":      {cfg.TombstoneTTL, 7 * 24 * time.Hour},
	}
	if os.Getenv("NODE_ID") == "" {
		checks["NodeID"] = [2]any{cfg.NodeID, hostname}
	}
	for name, c := range checks {
		if c[0] != c[1] {
			t.Errorf("%s: got %v, want %v", name, c[0], c[1])
		}
	}
}

func TestConfigFromEnv(t *testing.T) {
	t.Setenv("PORT", "9000")
	t.Setenv("SHARD_ID", "2")
	t.Setenv("NODE_ID", "storage-2-a")
	t.Setenv("HEARTBEAT_INTERVAL", "500ms")
	t.Setenv("TOMBSTONE_TTL", "1h")
	t.Setenv("NODE_ADDRESS", "")
	cfg := config.Load()

	if cfg.Port != "9000" || cfg.ShardID != 2 || cfg.NodeID != "storage-2-a" {
		t.Errorf("got port=%s shard=%d node=%s", cfg.Port, cfg.ShardID, cfg.NodeID)
	}
	if cfg.HeartbeatInterval != 500*time.Millisecond || cfg.TombstoneTTL != time.Hour {
		t.Errorf("got heartbeat=%v ttl=%v", cfg.HeartbeatInterval, cfg.TombstoneTTL)
	}
	if cfg.Address != "http://localhost:9000" {
		t.Errorf("default address should follow PORT, got %s", cfg.Address)
	}
}

// Unparseable numbers and durations fall back to the defaults instead of crashing.
func TestConfigBadValuesFallBack(t *testing.T) {
	t.Setenv("SHARD_ID", "two")
	t.Setenv("HEARTBEAT_INTERVAL", "often")
	cfg := config.Load()
	if cfg.ShardID != 0 || cfg.HeartbeatInterval != 2*time.Second {
		t.Errorf("got shard=%d heartbeat=%v", cfg.ShardID, cfg.HeartbeatInterval)
	}
}
