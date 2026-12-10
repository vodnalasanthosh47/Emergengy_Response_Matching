# Security (DevSecOps)

Security is checked at every stage a change goes through: the source code, its dependencies, the
built images and the running deployment. Each check is a **gate**: a finding above its threshold
fails the Jenkins build, so nothing vulnerable reaches Docker Hub or the cluster. Everything runs
through `secops/scan.sh` and `deploy/images.sh scan`; reports go to `secops/reports/` and are
archived with each build.

```mermaid
flowchart LR
  code[Code pushed] --> tests["Tests<br/>(coverage)"]
  tests --> sast["SAST & dependencies<br/>gosec · govulncheck · npm audit"]
  sast --> sonar["SonarQube<br/>quality gates"]
  sonar --> build[Build images] --> trivy["Trivy<br/>image scan"]
  trivy --> push["Push to Docker Hub"] --> deploy["Deploy<br/>(secrets from vault)"]
  deploy --> dast["OWASP ZAP<br/>scan of the live app"]
```

## Checks

| Stage | Tool | What it finds | Fails the build on |
|---|---|---|---|
| SAST (Go) | **gosec** | insecure Go code: missing server timeouts (Slowloris), integer overflow, file permissions, unchecked errors, log injection | any finding of medium severity or above |
| Dependencies (Go) | **govulncheck** | known vulnerabilities in Go modules that the code can actually reach | any reachable vulnerability |
| Dependencies (client) | **npm audit** | known vulnerabilities in the client's npm packages | high or critical |
| SAST + code quality | **SonarQube** | bugs, vulnerabilities, security hotspots, code smells and test coverage, for all 7 projects | the quality gate ("Sonar way": no new bugs or vulnerabilities, reviewed hotspots, 80% coverage on new code) |
| Images | **Trivy** | vulnerable OS packages and libraries inside every image, including every jar in the Spring images | a HIGH or CRITICAL vulnerability that has a fix |
| DAST | **OWASP ZAP** (baseline) | the deployed app as users get it, through the ingress: security headers, CSP, cookies, information leaks | any FAIL rule (passive scan: it browses, it doesn't attack) |
| SBOM | **CycloneDX** | the list of every library in each Spring jar (`META-INF/sbom/`) | — (a record kept with each build) |

**Accepted risks are explicit.** Every exception is written down with a reason:
`secops/zap-rules.tsv` for ZAP and `secops/trivyignore.yaml` for Trivy. Trivy exceptions also
carry an **expiry date**, so they get reviewed again rather than forgotten.

## What the checks caught

All fixed:

- **gosec:** 11 findings, including no read-header timeout on the Go servers, an unsafe int
  conversion in shard routing, a state directory that anyone could read, and caller input
  written to logs.
- **govulncheck:** 3 reachable vulnerabilities in the storage node's dependencies, fixed by
  upgrading the MongoDB driver, `compress` and `x/text`.
- **Trivy:** vulnerable libraries in the Spring images (fixed by upgrading Spring Boot) and in
  the Go and client images (dependency and base-image upgrades).
- **ZAP:** a leaked nginx version, missing or too-broad CSP directives, and no
  Permissions-Policy or cross-origin isolation. The headers now live in
  `client/security-headers.conf`.

## Protections built in

| Area | Measure |
|---|---|
| Secrets | none in git in plain text. Deploy secrets live in the encrypted **Ansible vault** and become a Kubernetes Secret; CI secrets (Docker Hub, Sonar token, kubeconfig, vault password) are **Jenkins credentials**, masked in logs |
| Images | minimal bases: **distroless** for Java and Go (no shell, no package manager), unprivileged nginx for the client; versions pinned |
| Pods | non-root, all Linux capabilities dropped, no privilege escalation; read-only root filesystem for the Java and Go services |
| Network | only the client, Grafana and Prometheus are reachable from outside (ingress); every backend Service is internal, reached only through the client's nginx; metrics endpoints are never routed by the ingress |
| Services | storage and internal APIs require an **internal token**; Prometheus may only list pods in one namespace (least-privilege Role) |
| App | JWT with roles on every endpoint, bcrypt-hashed passwords, older tokens revoked on a password change, short-lived stream tickets for SSE and WebSocket, pickup and delivery codes locked after repeated wrong guesses, a volunteer's identity hidden until they accept |
| Browser | strict CSP, `X-Frame-Options: DENY`, `nosniff`, Referrer-Policy, Permissions-Policy, COOP/CORP |
| Monitoring | security alerts for login-failure bursts, password-reset bursts and code guessing (see [MONITORING.md](../deployment/MONITORING.md)) |

## Run locally

```bash
secops/scan.sh            # gosec, govulncheck, npm audit
```

```bash
docker compose -f local-setup/infra.compose.yml --profile secops up -d --wait sonarqube
```

```bash
SONAR_TOKEN=<token> secops/scan.sh sonar     # SonarQube at http://localhost:9000
```

```bash
deploy/images.sh build dev && deploy/images.sh scan dev    # Trivy
```

```bash
ZAP_TARGET=http://relieflink.local ZAP_DOCKER_ARGS="--network minikube --add-host relieflink.local:$(minikube ip)" secops/scan.sh zap
```

Details per tool: [`secops/README.md`](../../secops/README.md).
