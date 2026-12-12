# CI/CD pipeline (Jenkins)

The [`Jenkinsfile`](../../Jenkinsfile) takes a commit from GitHub all the way to a tested deployment
on Kubernetes:

1. Test the code.
2. Check it for security problems.
3. Build and scan the Docker images.
4. Push them to Docker Hub.
5. Deploy them with Ansible.
6. Test the live deployment.

Every stage is a gate: if one fails, the build stops, and nothing after it runs. That way, an
image that fails its tests or scans never reaches Docker Hub or the cluster.

```mermaid
flowchart LR
  A[Checkout] --> B

  subgraph B["Test (parallel)"]
    direction TB
    b1[Go] ~~~ b2[Resource + Request] ~~~ b3[Matching + Notification] ~~~ b4[Client]
  end

  B --> C

  subgraph C["Security scans (parallel)"]
    direction TB
    c1[gosec + govulncheck] ~~~ c2[npm audit]
  end

  C --> D[SonarQube<br/>quality gates]
  D --> E["Build images<br/>(4 parallel lanes)"]
  E --> F[Trivy<br/>image scan]
  F --> G[Push to<br/>Docker Hub]
  G --> H[Deploy to Kubernetes<br/>Ansible]
  H --> I[Test the deployment<br/>e2e + k6]
  I --> J[OWASP ZAP<br/>scan]
```

## Stages

| # | Stage | What it does | Fails when |
|---|---|---|---|
| 1 | **Checkout** | Clones the `main` branch from GitHub and logs the commit being built. | the repository can't be reached |
| 2 | **Test** | Four parallel branches: both Go modules; the Spring services in two lanes of two (unit + Spring Boot integration tests); and the client (`npm ci` + vitest). All run with coverage. | any test fails |
| 3 | **Security scans** | In parallel: **gosec** and **govulncheck** on the Go code, **npm audit** on the client's packages. | a medium+ gosec finding, a reachable Go vulnerability, or a high/critical npm one |
| 4 | **SonarQube quality gates** | Sends all 7 projects with their coverage to SonarQube and waits for each quality gate. | a project fails its gate (new bugs or vulnerabilities, unreviewed hotspots, < 80% coverage on new code) |
| 5 | **Build images** | Builds the 7 images in 4 parallel lanes: Coordinator + storage node, two lanes of two Spring services, and the client. Each image is tagged with the **build number** and `latest`. | a build fails |
| 6 | **Scan images (Trivy)** | Scans every image's OS packages and libraries. | a HIGH or CRITICAL vulnerability with a fix (minus the reviewed exceptions in `secops/trivyignore.yaml`) |
| 7 | **Push images** | Logs in to Docker Hub with the token (via stdin, never on the command line), pushes both tags to `humanoid2005/relieflink-*`, and always logs out afterwards. | the push is refused |
| 8 | **Deploy to Kubernetes (Ansible)** | Runs `ansible-playbook deploy.yml` with this build's tag. Ansible applies every object in order and waits for each step, so the stage only passes once the new version is running. Steps: secrets from the vault, then MongoDB/RabbitMQ, then the storage tier with a primary per shard, then the services and client, then monitoring. | a rollout doesn't become ready |
| 9 | **Test the deployment (e2e, k6)** | Runs the end-to-end suite (92 checks) and the 12 k6 functional tests against the **live cluster**. | any check fails |
| 10 | **OWASP ZAP scan** | Scans the app the way a user sees it: through the ingress at `relieflink.local`, from minikube's network. | any FAIL rule (missing security headers, information leaks, ...) |

**Always, at the end** (pass or fail):
- Publishes the JUnit test results.
- Archives `secops/reports/**` with the build: coverage, gosec, Trivy, ZAP and k6 reports.
- Removes this build's local images, so the disk doesn't fill up.

## Why it's shaped this way

- **Fast feedback first.** Tests and cheap scans run before anything slow; images are built only
  from code that passed.
- **Parallel where independent, within the machine's memory.** Tests, scans and image builds
  run in parallel lanes. The Spring services go two per lane: four Maven builds at once, next
  to the running cluster and SonarQube, push a 16 GB machine into swap.
- **Scan before push.** Trivy runs before the push, so a vulnerable image never reaches
  Docker Hub.
- **One tag per build.** The build number identifies exactly what is deployed. A new tag makes
  Kubernetes roll the pods out (no downtime); an older tag rolls back.
- **Test what was deployed.** The e2e, k6 and ZAP stages run against the real deployment, not
  the source code.

## Parameters

Chosen with *Build with Parameters*; all on by default.

| Parameter | Turns off |
|---|---|
| `SONAR` | the SonarQube stage, for when SonarQube isn't running |
| `PUSH_IMAGES` | the push, and with it everything after it: the cluster pulls images from Docker Hub |
| `DEPLOY` | the deploy and the three stages that test the deployment |

## Credentials

Stored in Jenkins (*Manage Jenkins → Credentials*), masked in the logs, never in the repository.

| ID | Type | Used by |
|---|---|---|
| `dockerhub` | Username with password (Docker Hub access token) | Push images |
| `sonar-token` | Secret text | SonarQube quality gates |
| `kubeconfig` | Secret file (certificates embedded) | Deploy, deployment tests, ZAP |
| `ansible-vault-pass` | Secret file | Deploy (decrypts `deploy/ansible/secrets.yml`) |

## Settings

- One build at a time (`disableConcurrentBuilds`): two deploys must not race on the cluster.
- A 90-minute timeout, timestamps on every log line, and the last 10 builds kept.

## Setting up the job

1. Install Jenkins with the *Pipeline*, *Git* and *Credentials Binding* plugins. The `jenkins`
   user must be in the `docker` group, and Go, JDK 21, Maven, Node, Ansible and k6 must be
   installed on the machine.
2. Add the 4 credentials above.
3. Create a **Pipeline** job named `ReliefLink_Pipeline` with *Pipeline script from SCM*: Git,
   the repository URL, branch `*/main`, script path `Jenkinsfile`.
4. Start SonarQube and minikube (see [SETUP.md](../deployment/SETUP.md)), then *Build with Parameters*.
