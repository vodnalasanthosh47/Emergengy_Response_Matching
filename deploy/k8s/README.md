# Kubernetes manifests (generated)

Every Kubernetes object ReliefLink runs, as plain YAML with all values filled in, one file per
object. **Generated for reading and review; do not edit.** The source is the Ansible templates in
`deploy/ansible/roles/<role>/templates/`, and the deploy is `deploy/ansible/deploy.yml`
(which the Jenkins pipeline runs with the build number as the image tag).

Regenerate after changing a template or `group_vars/all.yml`:

```bash
cd deploy/ansible && ansible-playbook export-manifests.yml
```

| Folder | Role | What it is |
|---|---|---|
| `cluster/` | cluster | the `relieflink` and `monitoring` namespaces |
| `secrets/` | secrets | `relieflink-secrets`: JWT secret, internal token, RabbitMQ, MongoDB and mail credentials |
| `platform/` | platform | MongoDB and RabbitMQ (StatefulSets with volumes), Mailpit |
| `storage/` | storage | the Coordinator, and one StatefulSet + headless Service per shard (2 storage nodes each) |
| `app/` | app | the four Spring services (Deployment, Service, autoscaler each), the client, and the ingress (`relieflink.local` → the client only; its nginx proxies the API) |
| `monitoring/` | monitoring | Prometheus (with read-only access to the app's pods), Grafana with the dashboards, and their ingress (`grafana.relieflink.local`, `prometheus.relieflink.local`) |

Deploy order is the folder order above: storage needs MongoDB, the services need storage and
RabbitMQ. `deploy.yml` waits for each step to be ready before the next.

**Secrets are placeholders** (`<from the Ansible vault>`): the real values exist only encrypted in
`deploy/ansible/secrets.yml`. So never `kubectl apply` this folder to a cluster: it would replace
the real secrets with the placeholders. Images show the default tag (`latest`); a pipeline deploy
uses that build's number instead.
