// Package config reads the storage node's settings from environment variables.
package config

import (
	"os"
	"strconv"
	"time"
)

type Config struct {
	Port              string        // HTTP port this node listens on
	MongoURI          string        // local mongod, e.g. mongodb://localhost:27017
	MongoDB           string        // database name
	ShardID           int           // which shard this node belongs to
	NodeID            string        // unique node name (pod hostname)
	Address           string        // address the Coordinator uses to reach this node
	CoordinatorURL    string        // e.g. http://coordinator:8080
	InternalToken     string        // shared secret for X-Internal-Token
	HeartbeatInterval time.Duration // how often to heartbeat the Coordinator
	TombstoneTTL      time.Duration // how long deleted records are kept
}

func Load() Config {
	hostname, _ := os.Hostname()
	port := getEnv("PORT", "8081")
	return Config{
		Port:              port,
		MongoURI:          getEnv("MONGO_URI", "mongodb://localhost:27017"),
		MongoDB:           getEnv("MONGO_DB", "storage"),
		ShardID:           getInt("SHARD_ID", 0),
		NodeID:            getEnv("NODE_ID", hostname),
		Address:           getEnv("NODE_ADDRESS", "http://localhost:"+port),
		CoordinatorURL:    getEnv("COORDINATOR_URL", "http://localhost:8080"),
		InternalToken:     getEnv("INTERNAL_TOKEN", "dev-token"),
		HeartbeatInterval: getDuration("HEARTBEAT_INTERVAL", 2*time.Second),
		TombstoneTTL:      getDuration("TOMBSTONE_TTL", 7*24*time.Hour),
	}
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
