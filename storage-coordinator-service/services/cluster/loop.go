package cluster

import (
	"context"
	"time"
)

const electionCheckInterval = time.Second

// Run drives the failure detector and the election ticker until ctx is cancelled.
// One goroutine, two tickers: select waits for whichever fires next.
func (c *Cluster) Run(ctx context.Context) {
	heartbeats := time.NewTicker(c.cfg.HeartbeatInterval)
	defer heartbeats.Stop()
	elections := time.NewTicker(electionCheckInterval)
	defer elections.Stop()

	for {
		select {
		case <-ctx.Done():
			return
		case <-heartbeats.C:
			c.CheckHeartbeats()
		case <-elections.C:
			c.TryCloseElections()
		}
	}
}
