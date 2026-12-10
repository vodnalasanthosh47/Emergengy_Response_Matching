# ReliefLink: Emergency Resource Matching

A distributed, event-driven system that connects people who need emergency help (water, food,
medicine, shelter, transport) with the organisations that hold those resources and the
volunteers who deliver them. It matches them automatically and in real time, and runs on
Kubernetes.

## 1. Problem statement

In a disaster, help exists but doesn't reach the people who need it. Relief organisations hold
stock in depots, volunteers are willing to carry it, and people in need don't know whom to ask.
Coordination by phone and spreadsheets is slow, double-books stock and loses track of who is
where.

ReliefLink fixes the coordination:
- A person in need **raises a request** from their phone.
- The system **finds the nearest organisation** with enough stock and the **nearest free
  volunteer**, then reserves both.
- Everyone involved sees **live updates**, and **one-time codes** confirm each handover.

The system has to keep working under load and through failures. So the data is **sharded and
replicated** across storage nodes with automatic failover, matching runs **asynchronously**
through a message queue, and every stateless service scales horizontally.

### Roles

| Role | Who | What they do |
|---|---|---|
| **User** | a person in need | raises requests, tracks the volunteer live, confirms delivery with a code |
| **Volunteer** | an individual with capacity (kg) and optionally a vehicle (seats) | goes on duty, receives tasks, picks up stock and delivers it, drives people |
| **Organisation** | an NGO, government depot or shelter | lists its inventory (supplies, shelter beds), hands stock over to volunteers, checks guests in |

### Features

**Accounts and profiles**
- Register as a user, volunteer or organisation; log in with JWT; address search on a map.
- Edit your profile and address. Volunteers set their carrying capacity, vehicle seats and an
  on/off duty switch.
- Change your password, which signs out every other session. Forgot password works with a
  6-digit code sent by email.

**Requests (users)**
- Request **water, food or medicine** (delivered), a **shelter** bed (you go there) or
  **transport** (a volunteer drives you). Medicine is picked from a catalogue.
- Shelter with a ride: book beds and get a linked ride to the shelter.
- See every request and its status; cancel a request, or retry one that found no help.

**Automatic matching (system)**
- Each new request goes on a queue. The Matching Service takes the **nearest stock**, from up to
  3 pickups, and the **nearest free volunteer** whose capacity fits, then reserves both atomically
  so nothing is double-booked.
- No match yet: it retries with backoff (30 s, 2 min, 5 min). When an organisation adds matching
  stock, waiting requests are matched within seconds. After the match window a request becomes
  *unfulfilled* and can be retried.
- A volunteer who rejects or abandons a task is never offered it again; the request is matched
  to someone else.

**Delivery flow (volunteers and organisations)**
- Volunteers get tasks in real time and accept or reject them. Who the volunteer is stays hidden
  from the user and the organisation until the volunteer accepts.
- Pickup: the volunteer reads out a **pickup code**, the organisation confirms it, and the stock
  is deducted. Delivery: the user reads out a **delivery code**, the volunteer confirms it, and
  the request is complete.
- Transport: the passenger's code starts the trip; arrival completes it.
- Shelters: guests check in with their code and check out, and the beds come back.
- Organisations manage their inventory (add, deactivate, remove unused stock; mobile resources
  move) and see upcoming and past handovers and current guests.
- Volunteers see their past tasks and runs.

**Real time**
- Live notifications over Server-Sent Events, for every step of a request, to everyone involved.
- **Live GPS tracking**: the volunteer's app streams its position over a WebSocket, and the user
  watches it on a map.
- Short-lived, single-purpose stream tickets protect the streams.

**Platform**
- 3 shards × 2 storage nodes (primary + replica) behind one Coordinator: shard routing,
  replicated writes, heartbeats, elections with terms, automatic failover, and sync of a node
  that comes back.
- Prometheus metrics, 5 Grafana dashboards, 13 alert rules, and structured JSON logs with a
  request ID for following one request across services.
- A CI/CD pipeline with security gates: SonarQube, gosec, govulncheck, npm audit, Trivy and
  OWASP ZAP.

## 2. Architecture

![ReliefLink architecture](documentation/architecture/architecture.svg)

| Layer | Components | Tech |
|---|---|---|
| Client | single-page app; its nginx is the only way in and proxies the API | React, TypeScript, Vite, Leaflet, nginx |
| Services | Resource, Request, Matching, Notification: stateless, 2–4 replicas each, autoscaled | Java 21, Spring Boot 4 |
| Messaging | request events, retries with backoff, dead-letter queue, per-recipient notifications | RabbitMQ |
| Data mediation | the Coordinator: the only door to storage; hides sharding, replication and failover | Go |
| Storage | 3 shards × (primary + replica), partitioned by `crc32(token) mod 3` (geohash for places, ID hash otherwise) | Go storage nodes on MongoDB |
| Operations | Kubernetes (minikube), Ansible, Jenkins, Docker Hub, Prometheus, Grafana | |

Patterns: a **mediator** for storage (services never know where data lives),
**publish-subscribe** for matching and notifications, **compare-and-set** writes for
reservations, and **idempotent** message handling (at-least-once delivery).

The full architecture with the diagram: [ARCHITECTURE.md](documentation/architecture/ARCHITECTURE.md).

## 3. Documentation

In [`documentation/`](documentation/), in four folders. New here? Start with [SETUP.md](documentation/deployment/SETUP.md).

### [Architecture](documentation/architecture/): what the system is and how it works

| Document | What's in it |
|---|---|
| [ARCHITECTURE.md](documentation/architecture/ARCHITECTURE.md) | The system design: layers, services and their responsibilities, the messaging topology (exchanges, retry and dead-letter queues), and the storage tier's sharding, replication and failover. |
| [FUNCTIONAL_REQUIREMENTS.md](documentation/architecture/FUNCTIONAL_REQUIREMENTS.md) | Requirements FR01–FR19, each with its inputs, outputs and steps: from registration and matching to live tracking, storage elections and forgot password. Also the cross-cutting rules (auth, stream tickets, code verification). |
| [SCHEMA.md](documentation/architecture/SCHEMA.md) | Data model: storage keys and geo cells, the record wrapper and index fields, request types and fulfilment modes, the request lifecycle, and each collection's schema. |
| [IMPLEMENTATION_PLAN.md](documentation/architecture/IMPLEMENTATION_PLAN.md) | Step-by-step logic for every operation, per service (common library, Resource, Request, Matching, Notification, Coordinator, storage nodes), mapped to the requirements. |

### [Deployment](documentation/deployment/): setting it up, running it, watching it

| Document | What's in it |
|---|---|
| [SETUP.md](documentation/deployment/SETUP.md) | **Start here.** Tools to install, running locally or on minikube, creating your own secrets vault, setting up SonarQube, and troubleshooting. |
| [LOCAL_DEPLOYMENT.md](documentation/deployment/LOCAL_DEPLOYMENT.md) | Running on one machine: Docker Compose for RabbitMQ, MongoDB and Mailpit, our services as host processes, a deployment diagram, and how it differs from Kubernetes. |
| [KUBERNETES_DEPLOYMENT.md](documentation/deployment/KUBERNETES_DEPLOYMENT.md) | The Kubernetes setup: namespaces, Deployments vs StatefulSets, replicas and HPAs, Services and ports, ingress and URLs, probes, resources and pod security, with a deployment diagram. |
| [MONITORING.md](documentation/deployment/MONITORING.md) | Prometheus, Grafana, Loki, Alloy and Alertmanager: what each component exposes, the 5 dashboards, the 13 alert rules, and log search. |

### [CI/CD](documentation/ci-cd/): building, checking and shipping it

| Document | What's in it |
|---|---|
| [PIPELINE.md](documentation/ci-cd/PIPELINE.md) | The Jenkins CI/CD pipeline: the 10 stages from checkout to tests, security scans, image builds, Trivy, push, Ansible deploy and checks on the live deployment, plus parameters, credentials and how to set up the job. |
| [SECOPS.md](documentation/ci-cd/SECOPS.md) | The security gates (SonarQube, gosec, govulncheck, npm audit, Trivy, OWASP ZAP), what they caught, accepted risks, and the protections built into the code, images, pods and network. |

### [Tests](documentation/tests/): how it is tested

| Document | What's in it |
|---|---|
| [TESTS.md](documentation/tests/TESTS.md) | All tests: unit and component tests per module, Spring Boot integration tests, the end-to-end suite (92 checks) and k6 functional tests, plus load, stress, spike, soak and resilience tests. |

## Repository layout

```
client/                        React app (and its nginx config for production)
resource-service/              Spring Boot: accounts, profiles, inventory, forgot password
request-service/               Spring Boot: requests, tasks, codes, handovers, maintenance loop
matching-service/              Spring Boot: asynchronous matching worker
notification-service/          Spring Boot: SSE events, GPS WebSocket, live tracking
storage-coordinator-service/   Go: the Coordinator
storage-node/                  Go: one storage node of one shard
deploy/                        Ansible roles, rendered Kubernetes YAML, image script, monitoring, RabbitMQ definitions
local-setup/                   local run: Docker Compose, start/stop scripts, end-to-end check
tests/                         test runners and k6 tests
secops/                        security scan script and accepted-risk lists
Jenkinsfile                    the CI/CD pipeline
documentation/                 the documents above: architecture/, deployment/, ci-cd/, tests/
```
