package services

import (
	"context"
	"errors"
	"log"
	"net/http"
	"time"

	"storage-node/config"
	"storage-node/models"
)

const (
	maxRegisterBackoff = 10 * time.Second
	coordinatorTimeout = 3 * time.Second
)

// MembershipService keeps this node known to the Coordinator: it registers on start, then
// heartbeats with its freshness, registering again if the Coordinator has forgotten it.
type MembershipService struct {
	cfg   config.Config
	admin *AdminService
	http  *http.Client
}

func NewMembershipService(cfg config.Config, admin *AdminService) *MembershipService {
	return &MembershipService{cfg: cfg, admin: admin, http: &http.Client{Timeout: coordinatorTimeout}}
}

// Run blocks until ctx is cancelled.
func (s *MembershipService) Run(ctx context.Context) {
	s.registerUntilAccepted(ctx)

	ticker := time.NewTicker(s.cfg.HeartbeatInterval)
	defer ticker.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			err := s.heartbeat(ctx)
			if errors.Is(err, errUnknownNode) {
				log.Printf("coordinator forgot this node, registering again")
				s.registerUntilAccepted(ctx)
			} else if err != nil {
				log.Printf("heartbeat failed: %v", err)
			}
		}
	}
}

// registerUntilAccepted retries with exponential backoff (1s, 2s, 4s ... capped at 10s).
func (s *MembershipService) registerUntilAccepted(ctx context.Context) {
	backoff := time.Second
	for {
		err := s.register(ctx)
		if err == nil {
			log.Printf("registered with coordinator as %s (shard %d)", s.cfg.NodeID, s.cfg.ShardID)
			return
		}
		log.Printf("register failed, retrying in %v: %v", backoff, err)
		select {
		case <-ctx.Done():
			return
		case <-time.After(backoff):
		}
		backoff = min(2*backoff, maxRegisterBackoff)
	}
}

func (s *MembershipService) register(ctx context.Context) error {
	f, err := s.admin.Freshness(ctx)
	if err != nil {
		return err
	}
	return s.postToCoordinator(ctx, "/internal/nodes/register", models.Registration{
		NodeID: s.cfg.NodeID, ShardID: s.cfg.ShardID, Address: s.cfg.Address, Freshness: f,
	})
}

func (s *MembershipService) heartbeat(ctx context.Context) error {
	f, err := s.admin.Freshness(ctx)
	if err != nil {
		return err
	}
	return s.postToCoordinator(ctx, "/internal/nodes/heartbeat", models.Heartbeat{NodeID: s.cfg.NodeID, Freshness: f})
}
