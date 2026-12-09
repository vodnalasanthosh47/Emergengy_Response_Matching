# Security checks (DevSecOps)

Every change is checked for insecure code, vulnerable libraries and an insecure running app with
`secops/scan.sh`.
A check fails the build when it finds something above its threshold.

| Check | Tool | What it looks at | Fails on |
|---|---|---|---|
| Static analysis (SAST) | **SonarQube** | All 7 projects: bugs, vulnerabilities, security hotspots, code smells, test coverage | the project's quality gate (default "Sonar way": no new bugs or vulnerabilities, reviewed hotspots, 80% coverage on new code) |
| Go security rules | **gosec** | The Coordinator and storage node: unchecked errors, timeouts, file permissions, integer overflow, log injection, ... | any finding of medium severity or above (all findings also go to SonarQube) |
| Go vulnerable dependencies | **govulncheck** | Go modules, only vulnerabilities the code can actually reach | any reachable vulnerability |
| Java vulnerable dependencies (SCA) | **OWASP Dependency-Check** | Every library of the 4 Spring services, against the NVD | any CVSS 7.0 or higher |
| Client vulnerable dependencies | **npm audit** | The client's npm packages | high or critical |
| Dynamic scan (DAST) | **OWASP ZAP** baseline | The running client: headers, CSP, cookies, information leaks | any FAIL rule (passive scan: it browses, it does not attack) |
| Bill of materials | CycloneDX (Spring Boot) | Every library in each service jar, `META-INF/sbom/application.cdx.json` | (record kept with each build) |

## What they found and what changed

The first runs found real problems, all fixed:

- **gosec (11 findings):**
  - no `ReadHeaderTimeout` on either Go server (Slowloris);
  - an int → uint32 conversion in shard routing;
  - the state directory created with mode 0755;
  - errors ignored without saying why;
  - caller input written to a log line.
- **govulncheck:** 3 reachable vulnerabilities in the storage node's dependencies. The MongoDB driver went 2.3.0 → 2.4.2, `klauspost/compress` → 1.20.2 and `x/text` → 0.39.0.
- **ZAP on the production client image:**
  - the nginx version was leaked;
  - CSP directives with no fallback (`form-action`, `base-uri`, `object-src`) were missing;
  - the CSP used wildcard sources (`ws:`, `wss:`, `*.tile.openstreetmap.org`);
  - there was no Permissions-Policy and no cross-origin isolation.

  Headers now live in `client/security-headers.conf`.

Findings accepted on purpose are listed with their reason in `zap-rules.tsv` (ZAP) and
`dependency-check-suppressions.xml` (Dependency-Check, empty so far).

## Run locally

```bash
tests/run-tests.sh        # all tests with coverage (SonarQube reads it); not a security check itself
secops/scan.sh            # Go and client checks (no servers needed)
secops/scan.sh go         # gosec + govulncheck
secops/scan.sh java       # OWASP Dependency-Check (slow on its first run)
secops/scan.sh client     # npm audit
secops/scan.sh sonar      # all 7 projects into SonarQube, waiting for each quality gate
secops/scan.sh zap        # ZAP baseline against the running app (ZAP_TARGET, default the dev server)
```

Reports go to `secops/reports/` (not committed).

**SonarQube** runs in Docker and needs about 2 GB of memory:

```bash
docker compose -f local-setup/infra.compose.yml --profile secops up -d sonarqube
```

Open http://localhost:9000, log in as `admin` / `admin` (it asks for a new password), then My
Account → Security → generate a token, and:

```bash
SONAR_TOKEN=<your token> secops/scan.sh sonar
```

**Dependency-Check** downloads the whole NVD database on its first run. Without an API key that
takes hours; with one, a few minutes. Get a free key at https://nvd.nist.gov/developers/request-an-api-key,
then `export NVD_API_KEY=...` (never commit it) and `secops/scan.sh java`.

**ZAP against the production image** (what users actually get, not the dev server):

```bash
docker build -t relieflink-client client
docker run -d --rm --name zap-target -p 127.0.0.1:8088:8080 relieflink-client
ZAP_TARGET=http://host.docker.internal:8088 secops/scan.sh zap
docker stop zap-target
```
