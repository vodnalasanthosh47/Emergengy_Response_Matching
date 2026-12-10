# Setup

How to get ReliefLink running on your machine. Assumes **Docker** and **minikube** are installed
(Linux, or WSL on Windows). There are two ways to run it:

- **Local run**: our services run on your machine as processes, built from source. Best for
  development. See [LOCAL_DEPLOYMENT.md](LOCAL_DEPLOYMENT.md).
- **Kubernetes**: the published images on minikube, as in production. See
  [KUBERNETES_DEPLOYMENT.md](KUBERNETES_DEPLOYMENT.md).

## 1. Get the code and the tools

```bash
git clone <repository-url> SPE-Final-Project && cd SPE-Final-Project
```

| Tool | Version | Needed for |
|---|---|---|
| Go | 1.27+ | Coordinator and storage node (local run, tests) |
| Java + Maven | JDK 21, Maven 3.9+ | the 4 Spring services (local run, tests) |
| Node.js + npm | 20+ | the client and the end-to-end script |
| Ansible | 2.15+ with `kubernetes.core` | deploying to Kubernetes |
| k6 | latest | functional and load tests (optional) |

On Ubuntu, for example:

```bash
sudo snap install go --classic && sudo snap install k6
```

```bash
sudo apt install openjdk-21-jdk maven ansible python3-kubernetes
```

```bash
ansible-galaxy collection install kubernetes.core
```

Then install the client's packages:

```bash
cd client && npm ci && cd ..
```

Make sure Docker works without `sudo` (you are in the `docker` group; log out and back in after
adding yourself):

```bash
sudo usermod -aG docker $USER
```

## 2. Option A: run locally

```bash
local-setup/run-all.sh
```

This starts RabbitMQ, MongoDB and Mailpit in Docker, then builds and starts every service,
waiting for each one. Open **http://localhost:5173**. Emails (password reset codes) are at
http://localhost:8025.

```bash
MONITORING=1 local-setup/run-all.sh     # also Prometheus, Grafana, Loki (Grafana at :3000)
```

```bash
local-setup/stop-all.sh                 # stop (add --wipe to delete the data too)
```

## 3. Option B: deploy to Kubernetes (minikube)

### Start minikube (once)

```bash
minikube start --driver=docker --cpus=4 --memory=6g
```

```bash
minikube addons enable ingress
```

```bash
minikube addons enable metrics-server
```

Map the app's hostnames to minikube:

```bash
echo "$(minikube ip) relieflink.local grafana.relieflink.local prometheus.relieflink.local" | sudo tee -a /etc/hosts
```

### Create your secrets (once)

The secrets live in an encrypted Ansible vault, `deploy/ansible/secrets.yml`. The one in the
repository is encrypted with the maintainers' password, so make your own.

1. Choose a vault password and save it where `ansible.cfg` looks for it:

   ```bash
   mkdir -p ~/.ansible && openssl rand -base64 24 > ~/.ansible/relieflink-vault-pass && chmod 600 ~/.ansible/relieflink-vault-pass
   ```

2. RabbitMQ needs its password as a hash. Pick a RabbitMQ password and hash it:

   ```bash
   docker run --rm rabbitmq:3.13-management rabbitmqctl hash_password '<rabbitmq password>' | tail -1
   ```

3. Replace the vault with your own values:

   ```bash
   cd deploy/ansible && rm secrets.yml && ansible-vault create secrets.yml
   ```

   ```yaml
   jwt_secret: "<at least 32 random characters: openssl rand -base64 48>"
   internal_token: "<random: openssl rand -hex 32>"
   rabbitmq_username: relieflink
   rabbitmq_password: "<rabbitmq password>"
   rabbitmq_password_hash: "<hash from step 2>"
   mongo_username: relieflink
   mongo_password: "<random>"
   mail_username: ""
   mail_password: ""
   grafana_admin_password: "<random>"
   ```

   Mailpit (the cluster's mail catcher) needs no mail credentials, so those stay empty.

### Deploy

```bash
cd deploy/ansible && ansible-playbook deploy.yml
```

This pulls the latest images from Docker Hub (`humanoid2005/relieflink-*`) and deploys everything
in order, waiting for each step. The first run takes a few minutes. Check it:

```bash
kubectl -n relieflink get pods
```

| What | URL |
|---|---|
| App | http://relieflink.local |
| Grafana | http://grafana.relieflink.local |
| Prometheus | http://prometheus.relieflink.local |

## 4. SonarQube (code quality and security)

SonarQube runs in Docker, next to either option. It needs about 2 GB of memory and 1–2 minutes
to start.

```bash
docker compose -f local-setup/infra.compose.yml --profile secops up -d --wait sonarqube
```

1. Open **http://localhost:9000** and log in as `admin` / `admin`. It asks you to set a new
   password right away; that password replaces `admin` from then on.
2. Create a token: **My Account → Security → Generate Tokens**, type *Global Analysis Token*.
   Copy it; it is shown only once.
3. Run the tests first (SonarQube reads their coverage), then scan all 7 projects. Each waits for
   its quality gate:

   ```bash
   tests/run-tests.sh
   ```

   ```bash
   SONAR_TOKEN=<your token> secops/scan.sh sonar
   ```

The results are at http://localhost:9000/projects. For the Jenkins pipeline, store the same token
as a *Secret text* credential with the ID `sonar-token`.

SonarQube doesn't restart on its own: after a reboot, run the `docker compose ... up` command
again. Its projects and tokens are kept in Docker volumes.

## 5. Check that it works

```bash
tests/run-tests.sh                                   # unit + integration tests (nothing running needed)
```

```bash
node --experimental-websocket local-setup/e2e.mjs    # end-to-end, against the local run
```

```bash
tests/run-cluster-tests.sh                           # end-to-end + k6, against Kubernetes
```

More in [TESTS.md](../tests/TESTS.md). Security checks: [SECOPS.md](../ci-cd/SECOPS.md). Monitoring:
[MONITORING.md](MONITORING.md).

## Troubleshooting

| Problem | Fix |
|---|---|
| `permission denied` on the Docker socket | you are not in the `docker` group yet: log out and back in |
| A port is in use (8082–8085, 5173, 5672, 27017) | stop whatever holds it, or stop an earlier run with `local-setup/stop-all.sh` |
| `relieflink.local` doesn't load | check the `/etc/hosts` line matches `minikube ip`, and that the ingress addon is enabled |
| Pods stuck `Pending` | minikube is short of CPU or memory: start it with the sizes above |
| `Decryption failed` from Ansible | the vault password file doesn't match `secrets.yml`; recreate `secrets.yml` (step "Create your secrets") |
| `Failed to connect to localhost:9000` in a Sonar scan | SonarQube isn't running (stopped after a reboot): start it again (section 4) and wait for `curl -s localhost:9000/api/system/status` to say `UP` |
| SonarQube login fails with `admin` / `admin` | the password was changed on first login; use that one. Forgot it: remove the `relieflink-local_sonarqube-data` volume to start fresh, then create a new token |
| Sonar scan gets `401 Unauthorized` | the token is wrong or was deleted: generate a new one (and update `sonar-token` in Jenkins) |
| Out of disk | `docker builder prune -af` and `docker image prune -af` |
