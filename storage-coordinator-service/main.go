// Coordinator: the single entry point to storage. It tracks every storage node, routes each key
// to its shard, replicates writes, and handles failover and recovery.
package main

import (
	"context"
	"errors"
	"log"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"storage-coordinator-service/config"
	"storage-coordinator-service/controllers"
	"storage-coordinator-service/repository"
	"storage-coordinator-service/services/cluster"
	"storage-coordinator-service/services/data"
	"storage-coordinator-service/services/metrics"
	"storage-coordinator-service/services/router"
)

const shutdownTimeout = 10 * time.Second

func main() {
	setupLogging()
	cfg := config.Load()
	// root lives until SIGINT/SIGTERM.
	root, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	state, err := cluster.New(cfg, time.Now, repository.NewStateFile(cfg.StateFile))
	if err != nil {
		log.Fatalf("load %s: %v", cfg.StateFile, err)
	}
	log.Printf("coordinator starting: %d shards × %d nodes, state in %s",
		cfg.ShardCount, cfg.NodesPerShard, cfg.StateFile)

	nodes := data.NewNodeAPI(cfg.InternalToken)
	state.OnPromote(func(address string, term int64) { pushTerm(root, nodes, address, term) })
	syncs := data.NewSyncService(state, nodes, time.Now, cfg.TombstoneTTL, cfg.SyncOverlap)
	state.OnNeedsSync(func(nodeID string) { syncs.Sync(root, nodeID) })

	handler := router.New(cfg.InternalToken, router.Handlers{
		Membership: controllers.NewMembershipController(state),
		Cluster:    controllers.NewClusterController(state),
		Admin:      controllers.NewAdminController(state),
		Data: controllers.NewDataController(
			data.NewReadService(state, nodes, cfg.ShardCount),
			data.NewWriteService(state, nodes, cfg.ShardCount),
		),
		Query: controllers.NewQueryController(data.NewQueryService(state, nodes, cfg.ShardCount)),
	})

	metrics.RegisterCluster(state)

	// Failure detector + election ticker; stops when root is cancelled.
	go state.Run(root)

	// ReadHeaderTimeout: a client that sends headers slowly (Slowloris) cannot hold connections open.
	serve(root, &http.Server{Addr: ":" + cfg.Port, Handler: withMetrics(handler), ReadHeaderTimeout: 10 * time.Second})
}

// pushTerm tells a new primary its shard's term. Best-effort: if it fails, the next write
// carries the term anyway.
func pushTerm(ctx context.Context, nodes *data.NodeAPI, address string, term int64) {
	if err := nodes.PushTerm(ctx, address, term); err != nil {
		log.Printf("push term %d to %s: %v", term, address, err)
	}
}

// serve runs the HTTP server until root is cancelled, then lets in-flight requests finish.
func serve(root context.Context, srv *http.Server) {
	go func() {
		log.Printf("listening on %s", srv.Addr)
		if err := srv.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
			log.Fatalf("http server: %v", err)
		}
	}()

	<-root.Done()
	log.Printf("shutting down")
	ctx, cancel := context.WithTimeout(context.Background(), shutdownTimeout)
	defer cancel()
	if err := srv.Shutdown(ctx); err != nil {
		log.Printf("shutdown: %v", err)
	}
}

// withMetrics adds GET /metrics (for Prometheus; never routed through the ingress) and counts and
// times every other request.
func withMetrics(handler http.Handler) http.Handler {
	mux := http.NewServeMux()
	mux.Handle("GET /metrics", metrics.Handler())
	mux.Handle("/", metrics.Instrument(handler))
	return mux
}

// setupLogging switches every log line to JSON when LOG_FORMAT=json (in containers, so Loki can
// search the fields). slog.SetDefault also sends the log package's output through it.
func setupLogging() {
	if os.Getenv("LOG_FORMAT") == "json" {
		slog.SetDefault(slog.New(slog.NewJSONHandler(os.Stdout, nil)))
	}
}
