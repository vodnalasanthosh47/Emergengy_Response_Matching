# Kubernetes deployment

How ReliefLink runs on Kubernetes (single-node minikube): what objects exist, how they connect,
how they scale and how you reach them. Ansible creates everything (`deploy/ansible/`); the rendered
YAML of every object is in [`deploy/k8s/`](../../deploy/k8s/README.md), for reading.
For running on one machine without Kubernetes, see [LOCAL_DEPLOYMENT.md](LOCAL_DEPLOYMENT.md).

## Architecture

```mermaid
flowchart TB
  user([Browser]) -->|relieflink.local| ing
  ops([Operator]) -->|grafana.relieflink.local<br/>prometheus.relieflink.local| ingm

  subgraph ic["ingress-nginx (minikube addon) · node ports 80"]
    ing["Ingress relieflink<br/>host relieflink.local → client:8080"]
    ingm["Ingress monitoring<br/>grafana → :3000 · prometheus → :9090"]
  end

  subgraph ns1["namespace: relieflink"]
    direction TB
    client["client<br/>Deployment ×2 · nginx :8080<br/>serves the SPA + reverse-proxies the API"]

    subgraph spring["Stateless services · Deployment + Service + HPA (2–4 pods, 70% CPU)"]
      res["resource-service :8082"]
      req["request-service :8083"]
      match["matching-service :8084"]
      notif["notification-service :8085"]
    end

    subgraph storage["Storage tier · fixed size"]
      coord["coordinator<br/>StatefulSet ×1 :8080<br/>PVC 100Mi (term state)"]
      s0["storage-0<br/>StatefulSet ×2 :8081"]
      s1["storage-1<br/>StatefulSet ×2 :8081"]
      s2["storage-2<br/>StatefulSet ×2 :8081"]
    end

    subgraph platform["Platform"]
      mq[("rabbitmq<br/>StatefulSet ×1<br/>:5672 · UI :15672 · metrics :15692<br/>PVC 1Gi")]
      mongo[("mongodb<br/>StatefulSet ×1 :27017<br/>PVC 2Gi · one DB per storage pod")]
      mail["mailpit<br/>Deployment ×1<br/>SMTP :1025 · UI :8025"]
    end
  end

  subgraph ns2["namespace: monitoring"]
    prom["prometheus<br/>Deployment ×1 :9090<br/>PVC 2Gi"]
    graf["grafana<br/>Deployment ×1 :3000<br/>4 provisioned dashboards"]
  end

  ing --> client
  client -->|/auth /me /resources /catalogue| res
  client -->|/requests /tasks /handovers| req
  client -->|/events SSE · /tracking WebSocket| notif

  res & req & match & notif -->|which node is primary?| coord
  res & req & match & notif -->|reads / writes| s0 & s1 & s2
  coord -.->|heartbeats, elections| s0 & s1 & s2
  s0 & s1 & s2 --> mongo
  res & req & match & notif <-->|events| mq
  res -->|password-reset email| mail

  ingm --> graf & prom
  graf --> prom
  prom -.->|scrapes annotated pods + RabbitMQ| ns1
```

**One way in.** Only the client, Grafana and Prometheus are reachable from outside the cluster,
through the ingress. Every backend Service is `ClusterIP` (internal only). The browser talks only
to `relieflink.local`, and the client's nginx forwards API paths to the right service inside the
cluster, so the services are never called directly from outside.

## Namespaces

| Namespace | Holds |
|---|---|
| `relieflink` | the app: client, 4 Spring services, Coordinator, storage nodes, MongoDB, RabbitMQ, Mailpit, the `relieflink-secrets` Secret |
| `monitoring` | Prometheus and Grafana |
| `ingress-nginx` | the ingress controller (minikube addon) |

## Workloads

| Component | Kind | Replicas | Port(s) | Image | Storage |
|---|---|---|---|---|---|
| client | Deployment | 2 | 8080 | `humanoid2005/relieflink-client` (nginx) | — |
| resource-service | Deployment + HPA | 2–4 | 8082 | `humanoid2005/relieflink-resource-service` | — |
| request-service | Deployment + HPA | 2–4 | 8083 | `humanoid2005/relieflink-request-service` | — |
| matching-service | Deployment + HPA | 2–4 | 8084 | `humanoid2005/relieflink-matching-service` | — |
| notification-service | Deployment + HPA | 2–4 | 8085 | `humanoid2005/relieflink-notification-service` | — |
| coordinator | StatefulSet | 1 | 8080 | `humanoid2005/relieflink-coordinator` | PVC 100Mi |
| storage-0 / -1 / -2 | StatefulSet (one per shard) | 2 each (6 pods) | 8081 | `humanoid2005/relieflink-storage-node` | in MongoDB |
| mongodb | StatefulSet | 1 | 27017 | `mongo:7.0` | PVC 2Gi |
| rabbitmq | StatefulSet | 1 | 5672, 15672, 15692 | `rabbitmq:3.13-management` | PVC 1Gi |
| mailpit | Deployment | 1 | 1025, 8025 | `axllent/mailpit:v1.21` | — |
| prometheus | Deployment (Recreate) | 1 | 9090 | `prom/prometheus:v3.5.0` | PVC 2Gi |
| grafana | Deployment | 1 | 3000 | `grafana/grafana:12.1.0` | — |

Images are tagged with the build number, so every deploy rolls out exactly that build.

### Deployments and ReplicaSets: stateless parts

The client and the four Spring services keep no state in the pod. Each is a **Deployment**, which
manages a **ReplicaSet**, which keeps the pods running. A new image tag makes a new ReplicaSet.
The rollout then scales it up while it scales the old one down, so there is no downtime, and
`kubectl rollout undo` switches back to the previous ReplicaSet.

Every replica is **active** (active-active). The Service load-balances over all **ready** pods,
and a pod that fails its readiness probe drops out of the rotation until it recovers.

### HorizontalPodAutoscaler

Each Spring service has an HPA: **min 2, max 4 pods, target 70% average CPU** (of the 250m CPU
request). metrics-server supplies the CPU numbers. The client stays at a fixed 2 replicas: it only
serves files and proxies requests, so 2 is for availability, not capacity.

### StatefulSets: the parts that must not scale freely

The storage design depends on fixed identities, so these use **StatefulSets** (stable pod names
and DNS, no ReplicaSets) and are never autoscaled:

- **Coordinator, exactly 1 pod.** It is the single source of truth for which node leads each
  shard. Two of them could promote two primaries, so it must not scale. Its election state
  (term, last acknowledged term) lives on a PVC, so a restart keeps it.
- **One StatefulSet per shard, 2 pods each** (`storage-<shard>-0`, `storage-<shard>-1`): one
  primary and one replica. Each pod's identity matters: `SHARD_ID` comes from the StatefulSet,
  `NODE_ID` and its own MongoDB database come from the pod name, and it advertises itself as
  `http://storage-<shard>-<n>.storage-<shard>:8081`. That address resolves through the
  **headless Service** (`clusterIP: None`, `publishNotReadyAddresses`), so the Coordinator can
  reach a node even before it is ready. If the primary dies, the Coordinator promotes the
  replica; Kubernetes restarts the dead pod and it rejoins as a replica.
- **MongoDB and RabbitMQ, 1 pod each**, with their data on PVCs (minikube's
  `standard` storage class).

## Services and networking

Every Service is `ClusterIP`; the Spring services, client, Grafana and Prometheus keep their
container port as the Service port. Pods find each other by DNS name:

| DNS name | Port | Used by |
|---|---|---|
| `client` | 8080 | the ingress |
| `resource-service`, `request-service`, `notification-service` | 8082, 8083, 8085 | the client's nginx (API proxy) |
| `matching-service` | 8084 | Prometheus only (it works from RabbitMQ events) |
| `coordinator` | 8080 | services and storage nodes |
| `storage-N-M.storage-N` (headless) | 8081 | services (data), Coordinator (health) |
| `mongodb` | 27017 | storage nodes |
| `rabbitmq` | 5672 | the four services |
| `mailpit` | 1025 | resource-service (SMTP) |
| `prometheus.monitoring` | 9090 | Grafana |

Pods run with `enableServiceLinks: false`, so Kubernetes doesn't inject variables like
`RABBITMQ_PORT=tcp://…`, which would override the apps' own settings.

### Client nginx routes

| Path | Goes to |
|---|---|
| `/auth/`, `/me`, `/resources`, `/catalogue/` | `resource-service:8082` |
| `/requests`, `/tasks`, `/handovers` | `request-service:8083` |
| `/events` (SSE), `/tracking/` (WebSocket) | `notification-service:8085`, unbuffered, 1 h read timeout |
| `/assets/` | static files, cached for 1 year |
| everything else | `index.html` (single-page app routing) |
| `/healthz` | probe endpoint |

## Ingress and URLs

Two Ingress objects (class `nginx`), served by the minikube ingress addon on the node's IP, port 80:

| URL | Ingress | Backend |
|---|---|---|
| http://relieflink.local | `relieflink` (ns relieflink) | `client:8080` |
| http://grafana.relieflink.local | `monitoring` (ns monitoring) | `grafana:3000` |
| http://prometheus.relieflink.local | `monitoring` (ns monitoring) | `prometheus:9090` |

Internal tools (RabbitMQ UI, Mailpit UI, the Coordinator) have no ingress. Use a port-forward:

```bash
kubectl -n relieflink port-forward svc/mailpit 8025:8025
```

```bash
kubectl -n relieflink port-forward svc/rabbitmq 15672:15672
```

## Monitoring

- **Prometheus** finds its targets with Kubernetes service discovery. It scrapes every pod in
  `relieflink` annotated `prometheus.io/scrape: "true"` (Spring services at
  `/actuator/prometheus`, the Coordinator and storage nodes at `/metrics`), plus RabbitMQ on
  `:15692` (overall and per-queue metrics). Its ServiceAccount has a Role in `relieflink` that only
  allows listing pods. Data is on a 2Gi PVC; the `Recreate` strategy stops two Prometheus pods
  from sharing that volume.
- **Grafana** comes with Prometheus as its data source and 4 dashboards in the *ReliefLink* folder:
  Services, Requests & matching, Storage tier, Live updates & security. The admin password is in
  the `grafana` Secret (from the Ansible vault).

## Health, resources and security

- **Probes.** Spring services: liveness `/actuator/health/liveness`, readiness
  `/actuator/health/readiness`, and a startup probe for the JVM's slow start. Coordinator and
  storage nodes: `/health`. Client: `/healthz`.
- **Requests and limits.** Spring 250m CPU / 384Mi, limit 512Mi. Go services 50m / 64Mi, limit
  128Mi. Client 20m / 32Mi, limit 64Mi.
- **Pod security.** Every app pod runs as non-root with all capabilities dropped and no privilege
  escalation. The Spring and Go services use distroless images (uid 65532) with a read-only root
  filesystem, plus an `emptyDir` at `/tmp`; the client uses unprivileged nginx (uid 101).
- **Secrets.** JWT secret, internal token, and the MongoDB, RabbitMQ and mail credentials are in
  the `relieflink-secrets` Secret, created from the encrypted Ansible vault, never stored in git
  in plain text.

## Deploy and access

Prerequisites (once):

```bash
minikube start --driver=docker --cpus=4 --memory=6g
```

```bash
minikube addons enable ingress
```

```bash
minikube addons enable metrics-server
```

```bash
echo "$(minikube ip) relieflink.local grafana.relieflink.local prometheus.relieflink.local" | sudo tee -a /etc/hosts
```

Deploy (applies everything in order and waits for each step: namespaces → secrets → MongoDB,
RabbitMQ, Mailpit → Coordinator and storage, with a primary per shard → services and client →
monitoring):

```bash
cd deploy/ansible && ansible-playbook deploy.yml -e image_tag=latest
```

Look around:

```bash
kubectl -n relieflink get deploy,sts,rs,hpa,svc,ingress,pvc
```

```bash
kubectl -n relieflink get pods -o wide
```
