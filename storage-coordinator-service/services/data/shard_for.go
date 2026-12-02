// Package data routes reads (and, later, writes and queries) to the right storage nodes.
package data

import (
	"fmt"
	"hash/crc32"
	"strings"

	"storage-coordinator-service/services/cluster"
)

// ShardFor returns the shard that owns key. A key is "collection:routingToken:id", e.g.
// "request:ab12cd34:<uuid>". Only the routing token is hashed, so the Coordinator never needs to
// know what kind of record it is, and every key with the same token lands on the same shard.
func ShardFor(key string, shardCount int) (int, error) {
	parts := strings.SplitN(key, ":", 3)
	if len(parts) < 3 || parts[0] == "" || parts[1] == "" || parts[2] == "" {
		return 0, fmt.Errorf("%w: key must look like collection:token:id", cluster.ErrBadRequest)
	}
	return shardOfToken(parts[1], shardCount), nil
}

func shardOfToken(token string, shardCount int) int {
	// int holds any uint32 on the 64-bit platforms we build for, so this is the same crc32 mod n
	// without converting shardCount to a narrower type.
	return int(crc32.ChecksumIEEE([]byte(token))) % shardCount
}
