package models

// Registration is sent to the Coordinator's POST /internal/nodes/register.
type Registration struct {
	NodeID  string `json:"nodeId"`
	ShardID int    `json:"shardId"`
	Address string `json:"address"`
	Freshness
}

// Heartbeat is sent to the Coordinator's POST /internal/nodes/heartbeat.
type Heartbeat struct {
	NodeID string `json:"nodeId"`
	Freshness
}
