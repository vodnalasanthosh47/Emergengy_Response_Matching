// Package config reads the Coordinator's settings from environment variables.
package config

import (
	"os"
	"strconv"
	"time"
)

type Config struct {
	Port              string        // HTTP port the Coordinator listens on
	InternalToken     string        // shared secret for X-Internal-Token
	ShardCount        int           // number of shards (3)
	NodesPerShard     int           // nodes expected per shard (primary + replicas)
	HeartbeatInterval time.Duration // how often nodes heartbeat; also the failure-detector tick
	MissedHeartbeats  int           // a node silent this many intervals is marked DOWN
	ElectionTimeout   time.Duration // an election closes after this even if not every node is back
	TombstoneTTL      time.Duration // must match the storage nodes' TTL
	SyncOverlap       time.Duration // a recovery sync starts this much before consistentUpTo
	StateFile         string        // where each shard's term and lastAckTerm survive restarts
}

func Load() Config {
	return Config{
		Port:              getEnv("PORT", "8080"),
		InternalToken:     getEnv("INTERNAL_TOKEN", "dev-token"),
		ShardCount:        getInt("SHARD_COUNT", 3),
		NodesPerShard:     getInt("NODES_PER_SHARD", 2),
		HeartbeatInterval: getDuration("HEARTBEAT_INTERVAL", 2*time.Second),
		MissedHeartbeats:  getInt("MISSED_HEARTBEATS", 3),
		ElectionTimeout:   getDuration("ELECTION_TIMEOUT", 60*time.Second),
		TombstoneTTL:      getDuration("TOMBSTONE_TTL", 7*24*time.Hour),
		SyncOverlap:       getDuration("SYNC_OVERLAP", 30*time.Second),
		StateFile:         getEnv("STATE_FILE", "state.json"),
	}
}

// DownAfter is how long a node may stay silent before it is marked DOWN.
func (c Config) DownAfter() time.Duration {
	return time.Duration(c.MissedHeartbeats) * c.HeartbeatInterval
}

func getEnv(key, fallback string) string {
	if v := os.Getenv(key); v != "" {
		return v
	}
	return fallback
}

func getInt(key string, fallback int) int {
	if n, err := strconv.Atoi(os.Getenv(key)); err == nil {
		return n
	}
	return fallback
}

func getDuration(key string, fallback time.Duration) time.Duration {
	if d, err := time.ParseDuration(os.Getenv(key)); err == nil {
		return d
	}
	return fallback
}
