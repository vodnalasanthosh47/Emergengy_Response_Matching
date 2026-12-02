# Generates the ReliefLink Grafana dashboards (JSON) from one description per panel.
#   python3 deploy/monitoring/grafana/generate_dashboards.py deploy/monitoring/grafana/dashboards
import json, sys, os
OUT = sys.argv[1]
PROM = {"type": "prometheus", "uid": "prometheus"}
LOKI = {"type": "loki", "uid": "loki"}

class Board:
    def __init__(self, uid, title, desc, tags, variables=()):
        self.uid, self.title, self.desc, self.tags = uid, title, desc, tags
        self.panels, self.y, self.x, self.rowh, self.id = [], 0, 0, 0, 1
        self.variables = list(variables)
    def row(self, title):
        self.newline()
        self.panels.append({"type": "row", "title": title, "id": self.id, "collapsed": False,
                            "gridPos": {"x": 0, "y": self.y, "w": 24, "h": 1}, "panels": []})
        self.id += 1; self.y += 1
    def newline(self):
        if self.x: self.y += self.rowh; self.x = 0; self.rowh = 0
    def add(self, p, w, h):
        if self.x + w > 24: self.newline()
        p["id"] = self.id; self.id += 1
        p["gridPos"] = {"x": self.x, "y": self.y, "w": w, "h": h}
        self.x += w; self.rowh = max(self.rowh, h)
        self.panels.append(p)
    def write(self):
        d = {"uid": self.uid, "title": self.title, "description": self.desc, "tags": self.tags,
             "schemaVersion": 41, "version": 1, "editable": True, "refresh": "10s",
             "time": {"from": "now-30m", "to": "now"}, "timezone": "browser",
             "templating": {"list": self.variables}, "annotations": {"list": []}, "panels": self.panels}
        with open(os.path.join(OUT, self.uid + ".json"), "w") as f:
            json.dump(d, f, indent=2); f.write("\n")

def targets(exprs, ds=PROM):
    return [{"refId": chr(65 + i), "datasource": ds, "expr": e, "legendFormat": l} for i, (e, l) in enumerate(exprs)]

def ts(title, exprs, unit="short", desc="", stack=False):
    return {"type": "timeseries", "title": title, "description": desc, "datasource": PROM, "targets": targets(exprs),
            "fieldConfig": {"defaults": {"unit": unit, "custom": {"fillOpacity": 15 if stack else 5, "lineWidth": 2,
                            "stacking": {"mode": "normal" if stack else "none"}}}, "overrides": []},
            "options": {"legend": {"displayMode": "list", "placement": "bottom"}, "tooltip": {"mode": "multi"}}}

def stat(title, exprs, unit="short", desc="", thresholds=None, mappings=None, text_mode="auto"):
    th = thresholds or [{"color": "green", "value": None}]
    return {"type": "stat", "title": title, "description": desc, "datasource": PROM, "targets": targets(exprs),
            "fieldConfig": {"defaults": {"unit": unit, "thresholds": {"mode": "absolute", "steps": th},
                            "mappings": mappings or []}, "overrides": []},
            "options": {"colorMode": "background", "graphMode": "none", "textMode": text_mode,
                        "reduceOptions": {"calcs": ["lastNotNull"], "fields": "", "values": False}}}

def table(title, expr, desc=""):
    return {"type": "table", "title": title, "description": desc, "datasource": PROM,
            "targets": [{"refId": "A", "datasource": PROM, "expr": expr, "format": "table", "instant": True}],
            "options": {"showHeader": True}, "fieldConfig": {"defaults": {}, "overrides": []},
            "transformations": [{"id": "organize", "options": {"excludeByName": {"Time": True, "__name__": True}}}]}

def logs(title, expr, desc=""):
    return {"type": "logs", "title": title, "description": desc, "datasource": LOKI,
            "targets": [{"refId": "A", "datasource": LOKI, "expr": expr}],
            "options": {"showTime": True, "wrapLogMessage": True, "sortOrder": "Descending", "enableLogDetails": True}}

RED_GREEN = [{"color": "red", "value": None}, {"color": "green", "value": 1}]
UPDOWN = [{"type": "value", "options": {"0": {"text": "DOWN", "color": "red"}, "1": {"text": "UP", "color": "green"}}}]
P95 = 'histogram_quantile(0.95, sum by ({by}, le) (rate({m}[$__rate_interval])))'

# ---------------- 1. services overview ----------------
b = Board("relieflink-services", "ReliefLink · Services",
          "Is every service up, how busy is it, how often does it fail and how fast does it answer.", ["relieflink"])
b.row("Up")
for svc in ["resource-service", "request-service", "matching-service", "notification-service", "coordinator", "rabbitmq", "mongodb"]:
    b.add(stat(svc, [(f'min(up{{service="{svc}"}})', svc)], thresholds=RED_GREEN, mappings=UPDOWN), 3, 3)
b.add(stat("storage nodes up", [('sum(up{service="storage-node"})', "")], thresholds=[{"color": "red", "value": None}, {"color": "orange", "value": 4}, {"color": "green", "value": 6}]), 3, 3)
b.row("Spring services: traffic, errors, latency")
b.add(ts("Requests per second", [('sum by (application) (rate(http_server_requests_seconds_count[$__rate_interval]))', "{{application}}")], "reqps"), 8, 8)
b.add(ts("Server errors (5xx) per second", [('sum by (application) (rate(http_server_requests_seconds_count{status=~"5.."}[$__rate_interval]))', "{{application}}")], "reqps"), 8, 8)
b.add(ts("Latency p95", [(P95.format(by="application", m="http_server_requests_seconds_bucket"), "{{application}}")], "s"), 8, 8)
b.add(ts("Client errors (4xx) per second, by endpoint", [('sum by (application, uri, status) (rate(http_server_requests_seconds_count{status=~"4.."}[$__rate_interval])) > 0', "{{application}} {{uri}} {{status}}")], "reqps",
         desc="Expected in small numbers (wrong codes, expired tokens); a sudden rise on /auth is worth a look."), 12, 8)
b.add(ts("Slowest endpoints (p95)", [('topk(8, histogram_quantile(0.95, sum by (application, uri, le) (rate(http_server_requests_seconds_bucket[$__rate_interval]))))', "{{application}} {{uri}}")], "s"), 12, 8)
b.row("JVM")
b.add(ts("Heap used", [('sum by (application) (jvm_memory_used_bytes{area="heap"})', "{{application}}")], "bytes"), 8, 7)
b.add(ts("CPU", [('process_cpu_usage', "{{application}}")], "percentunit"), 8, 7)
b.add(ts("Live threads", [('jvm_threads_live_threads', "{{application}}")]), 8, 7)
b.row("Go services")
b.add(ts("Coordinator and storage nodes: requests per second", [('sum by (service) (rate(relieflink_http_requests_total[$__rate_interval]))', "{{service}}")], "reqps"), 12, 8)
b.add(ts("Coordinator and storage nodes: latency p95", [(P95.format(by="service", m="relieflink_http_request_duration_seconds_bucket"), "{{service}}")], "s"), 12, 8)
b.write()

# ---------------- 2. requests and matching ----------------
b = Board("relieflink-matching", "ReliefLink · Requests & matching",
          "Requests coming in, how matching keeps up, and what happens to them.", ["relieflink"])
b.row("Now")
b.add(stat("Waiting for matching", [('sum(rabbitmq_detailed_queue_messages_ready{queue="matching.requests"})', "")], thresholds=[{"color": "green", "value": None}, {"color": "orange", "value": 20}, {"color": "red", "value": 50}]), 4, 4)
b.add(stat("Parked for retry", [('sum(rabbitmq_detailed_queue_messages{queue=~"matching.retry.*"})', "")]), 4, 4)
b.add(stat("Dead-lettered", [('sum(rabbitmq_detailed_queue_messages{queue="matching.dead"})', "")], thresholds=[{"color": "green", "value": None}, {"color": "red", "value": 1}],
           desc="Requests that failed matching repeatedly. Anything here needs a look."), 4, 4)
b.add(stat("Matching consumers", [('sum(rabbitmq_detailed_queue_consumers{queue="matching.requests"})', "")], thresholds=[{"color": "red", "value": None}, {"color": "green", "value": 1}]), 4, 4)
b.add(stat("Time to match p95 (1h)", [('histogram_quantile(0.95, sum by (le) (rate(relieflink_match_time_seconds_bucket[1h])))', "")], "s"), 4, 4)
b.add(stat("Unfulfilled (24h)", [('sum(increase(relieflink_match_attempts_total{outcome="unfulfilled"}[24h]))', "")], thresholds=[{"color": "green", "value": None}, {"color": "orange", "value": 1}]), 4, 4)
b.row("Flow")
b.add(ts("Requests received per minute, by type", [('sum by (type) (rate(relieflink_requests_received_total[$__rate_interval])) * 60', "{{type}}")], "short", stack=True), 12, 8)
b.add(ts("Matching attempts per minute, by outcome", [('sum by (outcome) (rate(relieflink_match_attempts_total[$__rate_interval])) * 60', "{{outcome}}")], "short", stack=True), 12, 8)
b.add(ts("Time to match", [('histogram_quantile(0.5, sum by (le) (rate(relieflink_match_time_seconds_bucket[$__rate_interval])))', "median"),
                           ('histogram_quantile(0.95, sum by (le) (rate(relieflink_match_time_seconds_bucket[$__rate_interval])))', "p95")], "s",
         desc="From the start of the search to MATCHED. Requests that needed retries take 30 s, 2 min or 5 min longer."), 12, 8)
b.add(ts("Matching queues", [('sum by (queue) (rabbitmq_detailed_queue_messages{queue=~"matching.*"})', "{{queue}}")]), 12, 8)
b.add(ts("Requests finished per minute", [('sum by (status) (rate(relieflink_requests_finished_total[$__rate_interval])) * 60', "{{status}}")], stack=True), 12, 8)
b.add(ts("Refused pickup and delivery codes per minute", [('sum by (code, reason) (rate(relieflink_otp_rejected_total[$__rate_interval])) * 60', "{{code}} {{reason}}")]), 12, 8)
b.write()

# ---------------- 3. storage tier ----------------
b = Board("relieflink-storage", "ReliefLink · Storage tier",
          "Shards, primaries, failovers and the Coordinator. Kill a primary and watch it here.", ["relieflink"])
b.row("Shards")
for s in range(3):
    b.add(stat(f"Shard {s} primary", [(f'max(relieflink_storage_node_is_primary{{shard="{s}"}} == 1) by (node)', "{{node}}")],
               thresholds=[{"color": "green", "value": None}], text_mode="name",
               desc="The node taking this shard's writes. Empty means no primary: writes fail with 503."), 4, 4)
for s in range(3):
    b.add(stat(f"Shard {s} writable", [(f'relieflink_shard_has_primary{{shard="{s}"}}', "")], thresholds=RED_GREEN,
               mappings=[{"type": "value", "options": {"0": {"text": "NO PRIMARY", "color": "red"}, "1": {"text": "OK", "color": "green"}}}]), 4, 4)
b.add(ts("Term per shard", [('relieflink_shard_term', "shard {{shard}}")], desc="Goes up on every failover or lost replica."), 12, 8)
b.add(ts("Nodes by state", [('sum by (state) (relieflink_storage_nodes)', "{{state}}")], stack=True), 12, 8)
b.add(table("Nodes", 'relieflink_storage_node_is_primary', "1 = this shard's primary"), 8, 8)
b.add(ts("Elections open or blocked", [('relieflink_shard_election_open', "open, shard {{shard}}"), ('relieflink_shard_election_blocked', "blocked, shard {{shard}}")]), 16, 8)
b.row("Coordinator")
b.add(ts("Operations per second", [('sum by (route) (rate(relieflink_http_requests_total{service="coordinator", route=~".*(data|query).*"}[$__rate_interval]))', "{{route}}")], "reqps"), 12, 8)
b.add(ts("Latency p95 by operation", [('histogram_quantile(0.95, sum by (route, le) (rate(relieflink_http_request_duration_seconds_bucket{service="coordinator", route=~".*(data|query).*"}[$__rate_interval])))', "{{route}}")], "s"), 12, 8)
b.add(ts("Refused and failed operations", [('sum by (route, code) (rate(relieflink_http_requests_total{service="coordinator", code=~"409|5.."}[$__rate_interval]))', "{{route}} {{code}}")], "reqps",
         desc="409: a compare-and-set lost to a newer write (normal under contention). 503: no primary for the shard."), 12, 8)
b.add(ts("Storage node operations per second", [('sum by (node) (rate(relieflink_http_requests_total{service="storage-node"}[$__rate_interval]))', "{{node}}")], "reqps"), 12, 8)
b.row("MongoDB")
b.add(ts("Operations per second", [('sum by (legacy_op_type) (rate(mongodb_op_counters_total[$__rate_interval]))', "{{legacy_op_type}}")], "ops"), 12, 7)
b.add(ts("Connections", [('mongodb_connections{state="current"}', "current")]), 12, 7)
b.write()

# ---------------- 4. live updates and security ----------------
b = Board("relieflink-live", "ReliefLink · Live updates & security",
          "Event streams, GPS and push; and the signs of someone attacking logins or codes.", ["relieflink"])
b.row("Live updates")
b.add(stat("Event streams open", [('sum(relieflink_streams_open{kind="events"})', "")]), 6, 4)
b.add(stat("Tracking streams open", [('sum(relieflink_streams_open{kind="tracking"})', "")]), 6, 4)
b.add(stat("GPS sockets open", [('sum(relieflink_gps_sockets)', "")]), 6, 4)
b.add(stat("Push fallbacks (1h)", [('sum(increase(relieflink_push_total[1h]))', "")]), 6, 4)
b.add(ts("Open streams per replica", [('sum by (instance, kind) (relieflink_streams_open)', "{{instance}} {{kind}}")]), 12, 8)
b.add(ts("GPS frames per second", [('sum by (forwarded) (rate(relieflink_gps_frames_total[$__rate_interval]))', "forwarded={{forwarded}}")], "short", stack=True), 12, 8)
b.add(ts("Push fallbacks per minute", [('sum by (outcome) (rate(relieflink_push_total[$__rate_interval])) * 60', "{{outcome}}")]), 12, 8)
b.add(ts("Broker messages published / delivered", [('sum(rate(rabbitmq_global_messages_received_total[$__rate_interval]))', "published"), ('sum(rate(rabbitmq_global_messages_delivered_total[$__rate_interval]))', "delivered")], "short"), 12, 8)
b.row("Security signals")
b.add(ts("Failed logins per minute", [('sum(rate(http_server_requests_seconds_count{uri="/auth/login", status="401"}[$__rate_interval])) * 60', "failed logins")]), 8, 8)
b.add(ts("Password-reset activity per minute", [('sum by (uri, status) (rate(http_server_requests_seconds_count{uri=~"/auth/password/.*"}[$__rate_interval])) * 60', "{{uri}} {{status}}")]), 8, 8)
b.add(ts("Refused tokens (401/403) per minute", [('sum by (application, status) (rate(http_server_requests_seconds_count{status=~"401|403"}[$__rate_interval])) * 60', "{{application}} {{status}}")]), 8, 8)
b.add(table("Firing alerts", 'ALERTS{alertstate="firing"}'), 24, 6)
b.write()

# ---------------- 5. logs ----------------
svc_var = {"name": "service", "label": "Service", "type": "query", "datasource": LOKI, "query": {"label": "service", "stream": "", "type": 1, "refId": "LokiVariableQueryEditor-VariableQuery"},
           "includeAll": True, "multi": True, "current": {"text": "All", "value": "$__all"}, "refresh": 2}
search_var = {"name": "search", "label": "Search (e.g. a request ID)", "type": "textbox", "query": "", "current": {"text": "", "value": ""}}
level_var = {"name": "level", "label": "Level", "type": "custom", "query": "error,warn,info,debug", "includeAll": True, "multi": True, "current": {"text": "All", "value": "$__all"}, "allValue": ".*"}
b = Board("relieflink-logs", "ReliefLink · Logs",
          "Every service's logs in one place. Paste an X-Request-Id into the search box to follow one request across services.", ["relieflink"],
          variables=[svc_var, level_var, search_var])
b.add({"type": "timeseries", "title": "Log lines per second by level", "datasource": LOKI,
       "targets": [{"refId": "A", "datasource": LOKI, "expr": 'sum by (level) (rate({service=~"$service", level=~"$level"} |= "$search" [$__auto]))', "legendFormat": "{{level}}"}],
       "fieldConfig": {"defaults": {"custom": {"stacking": {"mode": "normal"}, "fillOpacity": 30}}, "overrides": []}}, 24, 6)
b.add(logs("Logs", '{service=~"$service", level=~"$level"} |= "$search"'), 24, 20)
b.write()
print("dashboards written")
