// Storage node: an agent next to one mongod. It stores whatever the Coordinator sends it and
// knows nothing about other shards.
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

	"storage-node/config"
	"storage-node/controllers"
	"storage-node/repository"
	"storage-node/services"
	"storage-node/services/metrics"
	"storage-node/services/router"
)

const shutdownTimeout = 10 * time.Second

func main() {
	setupLogging()
	cfg := config.Load()
	// root lives until SIGINT/SIGTERM; ctx only bounds the startup steps.
	root, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	ctx, cancel := context.WithTimeout(root, 10*time.Second)
	defer cancel()

	db, err := repository.Connect(ctx, cfg.MongoURI, cfg.MongoDB)
	if err != nil {
		log.Fatalf("connect mongo: %v", err)
	}
	if err := repository.EnsureIndexes(ctx, db); err != nil {
		log.Fatalf("ensure indexes: %v", err)
	}
	metaRepo := repository.NewMetaRepo(db)
	recordsRepo := repository.NewRecordsRepo(db)

	meta, err := metaRepo.LoadOrCreate(ctx)
	if err != nil {
		log.Fatalf("load meta: %v", err)
	}
	log.Printf("node %s (shard %d) starting, term=%d syncing=%v", cfg.NodeID, cfg.ShardID, meta.Term, meta.Syncing)

	adminService := services.NewAdminService(recordsRepo, metaRepo)
	handler := router.New(cfg.InternalToken, router.Handlers{
		Data: controllers.NewDataController(
			services.NewWriteService(recordsRepo, metaRepo),
			services.NewReadService(recordsRepo),
		),
		Query: controllers.NewQueryController(services.NewQueryService(recordsRepo)),
		Sync:  controllers.NewSyncController(services.NewSyncService(recordsRepo)),
		Admin: controllers.NewAdminController(adminService),
	})

	// Background loops stop when root is cancelled.
	go services.NewMembershipService(cfg, adminService).Run(root)
	go services.NewPurgeService(recordsRepo, cfg.TombstoneTTL).Run(root)

	// ReadHeaderTimeout: a client that sends headers slowly (Slowloris) cannot hold connections open.
	serve(root, &http.Server{Addr: ":" + cfg.Port, Handler: withMetrics(handler), ReadHeaderTimeout: 10 * time.Second})
	_ = db.Client().Disconnect(context.Background())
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
