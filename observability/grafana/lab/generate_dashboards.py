"""Generates the FinFlow Lab Grafana dashboards in dashboards/.

The JSON files are committed (Grafana provisions them as they are); edit
this script and run it again instead of editing the JSON by hand:

    python observability/grafana/lab/generate_dashboards.py
"""
import json
from pathlib import Path

OUT = Path(__file__).resolve().parent / "dashboards"
PROM = {"type": "prometheus", "uid": "prometheus"}
LOKI = {"type": "loki", "uid": "loki"}


class Board:
    def __init__(self):
        self.panels = []
        self.y = 0
        self.x = 0
        self.row_h = 0
        self.next_id = 1

    def _place(self, w, h):
        if self.x + w > 24:
            self.y += self.row_h
            self.x = 0
            self.row_h = 0
        pos = {"x": self.x, "y": self.y, "w": w, "h": h}
        self.x += w
        self.row_h = max(self.row_h, h)
        return pos

    def row(self, title):
        if self.x:
            self.y += self.row_h
        self.x, self.row_h = 0, 0
        self.panels.append({"id": self._id(), "type": "row", "title": title, "collapsed": False,
                            "gridPos": {"x": 0, "y": self.y, "w": 24, "h": 1}, "panels": []})
        self.y += 1

    def _id(self):
        i = self.next_id
        self.next_id += 1
        return i

    def add(self, panel, w, h):
        panel["id"] = self._id()
        panel["gridPos"] = self._place(w, h)
        self.panels.append(panel)


def targets(*exprs, legend=None, instant=False, fmt=None):
    out = []
    for i, e in enumerate(exprs):
        expr, leg = (e if isinstance(e, tuple) else (e, legend))
        t = {"refId": chr(65 + i), "expr": expr, "datasource": PROM}
        if leg:
            t["legendFormat"] = leg
        if instant:
            t["instant"] = True
            t["range"] = False
        if fmt:
            t["format"] = fmt
        out.append(t)
    return out


def ts(title, *exprs, unit="short", legend=None, desc=None, stack=False, min0=True):
    p = {"type": "timeseries", "title": title, "datasource": PROM, "targets": targets(*exprs, legend=legend),
         "fieldConfig": {"defaults": {"unit": unit, "custom": {"lineWidth": 1, "fillOpacity": 10,
                                                                 "stacking": {"mode": "normal" if stack else "none"}}},
                         "overrides": []},
         "options": {"legend": {"displayMode": "list", "placement": "bottom"}, "tooltip": {"mode": "multi"}}}
    if min0:
        p["fieldConfig"]["defaults"]["min"] = 0
    if desc:
        p["description"] = desc
    return p


def stat(title, expr, unit="short", red_from=1, desc=None):
    p = {"type": "stat", "title": title, "datasource": PROM, "targets": targets(expr, instant=True),
         "fieldConfig": {"defaults": {"unit": unit, "thresholds": {"mode": "absolute", "steps": [
             {"color": "green", "value": None}, {"color": "red", "value": red_from}]}}, "overrides": []},
         "options": {"colorMode": "background", "graphMode": "none",
                     "reduceOptions": {"calcs": ["lastNotNull"]}}}
    if desc:
        p["description"] = desc
    return p


def table(title, expr, columns, desc=None, sort=None):
    rename = {k: v for k, v in columns.items()}
    p = {"type": "table", "title": title, "datasource": PROM,
         "targets": targets(expr, instant=True, fmt="table"),
         "transformations": [{"id": "organize", "options": {
             "excludeByName": {"Time": True},
             "indexByName": {k: i for i, k in enumerate(columns)},
             "renameByName": rename}}],
         "fieldConfig": {"defaults": {}, "overrides": []},
         "options": {"showHeader": True, "sortBy": [{"displayName": sort, "desc": True}] if sort else []}}
    if desc:
        p["description"] = desc
    return p


def dashboard(uid, title, board, variables=None, annotations=None, links=None, time_from="now-30m"):
    annos = [{"builtIn": 1, "datasource": {"type": "grafana", "uid": "-- Grafana --"}, "enable": True,
              "hide": True, "iconColor": "rgba(0, 211, 255, 1)", "name": "Annotations & Alerts", "type": "dashboard"}]
    annos += annotations or []
    return {"uid": uid, "title": title, "tags": ["finflow", "lab"], "timezone": "browser", "schemaVersion": 39,
            "version": 1, "editable": False, "refresh": "5s", "time": {"from": time_from, "to": "now"},
            "annotations": {"list": annos}, "templating": {"list": variables or []},
            "links": links or [{"title": "FinFlow Lab", "type": "dashboards", "tags": ["lab"], "asDropdown": True,
                                "includeVars": False, "keepTime": True}],
            "panels": board.panels}


# Breakpoint switches as annotations, computed from the metric itself so
# they appear on every time series without the console.
BREAKPOINT_ANNOTATION = {
    "name": "Breakpoint switched", "enable": True, "iconColor": "orange", "datasource": PROM,
    "expr": "max by (breakpoint) (finflow_lab_breakpoint_active) != max by (breakpoint) (finflow_lab_breakpoint_active offset 10s)",
    "step": "10s", "titleFormat": "{{breakpoint}}", "textFormat": "breakpoint {{breakpoint}} switched",
    "useValueForTime": False,
}
CONSOLE_ANNOTATION = {
    "name": "Lab console", "enable": True, "iconColor": "purple",
    "datasource": {"type": "grafana", "uid": "-- Grafana --"},
    "target": {"type": "tags", "tags": ["lab"], "limit": 100, "matchAny": True},
}
ANNOTATIONS = [BREAKPOINT_ANNOTATION, CONSOLE_ANNOTATION]

TS = 'job="transaction-service"'
HTTP = f'http_server_requests_seconds_count{{{TS}, uri!~"/actuator.*|/lab.*"}}'

# ---------------------------------------------------------------------------
# lab-control: switches next to the effect on the whole system
# ---------------------------------------------------------------------------
b = Board()
b.row("Control")
b.add({"type": "text", "title": "Breakpoints",
       "description": "The lab console's control page. Every switch changes one breakpoint; the panels below show the effect.",
       "options": {"mode": "html", "content":
           '<iframe src="${console_url}/control.html?embed=1" style="width:100%;height:100%;border:0" '
           'title="Lab breakpoints"></iframe>'}}, 10, 16)
b.add({"type": "state-timeline", "title": "Active breakpoints", "datasource": PROM,
       "description": "Each row is a breakpoint; coloured while it is switched away from production behaviour.",
       "targets": targets("max by (breakpoint) (finflow_lab_breakpoint_active) > 0", legend="{{breakpoint}}"),
       "fieldConfig": {"defaults": {"color": {"mode": "fixed", "fixedColor": "red"},
                                    "mappings": [{"type": "value", "options": {"1": {"text": "ON", "color": "red"}}}]},
                       "overrides": []},
       "options": {"showValue": "never", "mergeValues": True, "rowHeight": 0.8,
                   "legend": {"showLegend": False}}}, 14, 8)
b.add(table("Damage invariants (0 = correct)",
            "max by (case, invariant) (finflow_lab_invariant)",
            {"case": "Case", "invariant": "Invariant", "Value": "Value"},
            desc="Measured every 5s by the service. Anything but 0 is the damage the active breakpoints cause.",
            sort="Value"), 9, 8)
b.add(stat("Breakpoints on", "sum(max by (breakpoint) (finflow_lab_breakpoint_active)) or vector(0)"), 5, 4)
b.add(stat("Firing alerts", 'count(ALERTS{alertstate="firing"}) or vector(0)'), 5, 4)

b.row("Effect on the system")
b.add(ts("Requests per second by endpoint", f"sum by (method, uri) (rate({HTTP}[1m]))",
         unit="reqps", legend="{{method}} {{uri}}"), 8, 8)
b.add(ts("p95 latency by endpoint",
         f'histogram_quantile(0.95, sum by (le, uri) (rate(http_server_requests_seconds_bucket{{{TS}, uri!~"/actuator.*|/lab.*"}}[1m])))',
         unit="s", legend="{{uri}}"), 8, 8)
b.add(ts("Responses by status",
         f"sum by (status) (rate({HTTP}[1m]))", unit="reqps", legend="{{status}}", stack=True), 8, 8)
b.add(ts("Database connections (Hikari)",
         (f"max(hikaricp_connections_active{{{TS}}})", "active"),
         (f"max(hikaricp_connections_pending{{{TS}}})", "waiting for a connection"),
         (f"max(hikaricp_connections_max{{{TS}}})", "max"),
         desc="Waiting threads mean connections are held too long: lock waits or a remote call inside a transaction."),
       8, 8)
b.add(ts("PostgreSQL locks by mode", 'sum by (mode) (pg_locks_count{datname="finflow"})', legend="{{mode}}"), 8, 8)
b.add(ts("Kafka consumer lag", "sum by (consumergroup, topic) (kafka_consumergroup_lag)",
         legend="{{consumergroup}} / {{topic}}"), 8, 8)
b.add(ts("Outbox backlog",
         ("max(finflow_outbox_pending)", "pending"),
         ("max(finflow_outbox_failed)", "failed"),
         ("max(finflow_outbox_oldest_pending_age_seconds)", "oldest pending (s)")), 8, 8)
b.add(ts("Circuit breakers (1 = state)",
         'max by (name, state) (resilience4j_circuitbreaker_state) > 0', legend="{{name}} {{state}}"), 8, 8)
b.add(ts("Tomcat busy threads",
         (f"max(tomcat_threads_busy_threads{{{TS}}})", "busy"),
         (f"max(tomcat_threads_config_max_threads{{{TS}}})", "max")), 8, 8)

control_vars = [{"name": "console_url", "label": "Lab console URL", "type": "textbox",
                 "query": "http://localhost:8090",
                 "current": {"text": "http://localhost:8090", "value": "http://localhost:8090"}}]
(OUT / "lab-control.json").write_text(json.dumps(
    dashboard("finflow-lab-control", "FinFlow Lab - control", b, control_vars, ANNOTATIONS), indent=2) + "\n")

# ---------------------------------------------------------------------------
# PostgreSQL
# ---------------------------------------------------------------------------
DB = 'datname="finflow"'
b = Board()
b.row("Activity")
b.add(ts("Connections by state", f"sum by (state) (pg_stat_activity_count{{{DB}}})", legend="{{state}}",
         stack=True), 8, 8)
b.add(ts("Transactions per second",
         (f"rate(pg_stat_database_xact_commit{{{DB}}}[1m])", "commit"),
         (f"rate(pg_stat_database_xact_rollback{{{DB}}}[1m])", "rollback"), unit="ops"), 8, 8)
b.add(ts("Cache hit ratio",
         f"rate(pg_stat_database_blks_hit{{{DB}}}[1m]) / (rate(pg_stat_database_blks_hit{{{DB}}}[1m]) + rate(pg_stat_database_blks_read{{{DB}}}[1m]))",
         unit="percentunit", legend="hit ratio"), 8, 8)
b.row("Locks and contention")
b.add(ts("Locks by mode", f"sum by (mode) (pg_locks_count{{{DB}}})", legend="{{mode}}"), 8, 8)
b.add(ts("Deadlocks (per 5 min)", f"increase(pg_stat_database_deadlocks{{{DB}}}[5m])", legend="deadlocks"), 8, 8)
b.add(ts("Longest running transaction",
         "(time() - min(pg_long_running_transactions_oldest_timestamp_seconds > 0)) or vector(0)",
         unit="s", legend="age",
         desc="Long transactions hold locks and connections; a remote call inside a transaction shows up here."), 8, 8)
b.row("Queries (pg_stat_statements)")
b.add(table("Top queries by total time (last 5 min)",
            f'topk(10, sum by (query) (rate(pg_stat_statements_seconds_total{{{DB}}}[5m])))',
            {"query": "Query", "Value": "Seconds per second"}, sort="Seconds per second",
            desc="Where the database spends its time. A missing index or an N+1 pattern climbs to the top."), 12, 10)
b.add(table("Top queries by calls (last 5 min)",
            f'topk(10, sum by (query) (rate(pg_stat_statements_calls_total{{{DB}}}[5m])))',
            {"query": "Query", "Value": "Calls per second"}, sort="Calls per second",
            desc="Many cheap calls per request usually means N+1."), 12, 10)
b.add(ts("Mean time per call, top 5",
         f'topk(5, sum by (query) (rate(pg_stat_statements_seconds_total{{{DB}}}[5m])) / sum by (query) (rate(pg_stat_statements_calls_total{{{DB}}}[5m])))',
         unit="s", legend="{{query}}"), 12, 8)
b.add(ts("Rows returned per second, top 5",
         f'topk(5, sum by (query) (rate(pg_stat_statements_rows_total{{{DB}}}[5m])))',
         unit="rps", legend="{{query}}"), 12, 8)
(OUT / "lab-postgres.json").write_text(json.dumps(
    dashboard("finflow-lab-postgres", "FinFlow Lab - PostgreSQL", b, annotations=ANNOTATIONS), indent=2) + "\n")

# ---------------------------------------------------------------------------
# Kafka and Redis
# ---------------------------------------------------------------------------
b = Board()
b.row("Kafka")
b.add(ts("Consumer lag by group and topic", "sum by (consumergroup, topic) (kafka_consumergroup_lag)",
         legend="{{consumergroup}} / {{topic}}"), 12, 8)
b.add(ts("Messages produced per second by topic",
         'sum by (topic) (rate(kafka_topic_partition_current_offset{topic!~"__.*"}[1m]))',
         unit="ops", legend="{{topic}}"), 12, 8)
b.add(ts("Consumed per second by group",
         "sum by (consumergroup, topic) (rate(kafka_consumergroup_current_offset[1m]))",
         unit="ops", legend="{{consumergroup}} / {{topic}}"), 12, 8)
b.add(ts("Consumer group members", "sum by (consumergroup) (kafka_consumergroup_members)",
         legend="{{consumergroup}}",
         desc="Drops and returns as consumers crash or rebalance; a rebalance can redeliver messages."), 12, 8)
b.row("Redis")
b.add(ts("Commands per second", "rate(redis_commands_processed_total[1m])", unit="ops", legend="commands"), 8, 8)
b.add(ts("Cache hit ratio",
         "rate(redis_keyspace_hits_total[1m]) / (rate(redis_keyspace_hits_total[1m]) + rate(redis_keyspace_misses_total[1m]))",
         unit="percentunit", legend="hit ratio"), 8, 8)
b.add(ts("Connected clients", "redis_connected_clients", legend="clients"), 8, 8)
b.row("Toxiproxy")
b.add(ts("Bytes through each proxy",
         "sum by (proxy, direction) (rate(toxiproxy_proxy_sent_bytes_total[1m]))",
         unit="Bps", legend="{{proxy}} {{direction}}",
         desc="Traffic between the service and its dependencies; it drops when a toxic cuts a connection."), 24, 8)
(OUT / "lab-kafka-redis.json").write_text(json.dumps(
    dashboard("finflow-lab-kafka-redis", "FinFlow Lab - Kafka, Redis and network", b, annotations=ANNOTATIONS),
    indent=2) + "\n")

# ---------------------------------------------------------------------------
# JVM, Hikari and Tomcat
# ---------------------------------------------------------------------------
JOB = 'job=~"$job"'
b = Board()
b.row("Connection pool (Hikari)")
b.add(ts("Connections",
         (f"sum by (job) (hikaricp_connections_active{{{JOB}}})", "{{job}} active"),
         (f"sum by (job) (hikaricp_connections_idle{{{JOB}}})", "{{job}} idle"),
         (f"sum by (job) (hikaricp_connections_pending{{{JOB}}})", "{{job}} waiting")), 12, 8)
b.add(ts("Time to get a connection (max)",
         f"max by (job) (hikaricp_connections_acquire_seconds_max{{{JOB}}})", unit="s", legend="{{job}}"), 12, 8)
b.add(ts("Time a connection is held (max)",
         f"max by (job) (hikaricp_connections_usage_seconds_max{{{JOB}}})", unit="s", legend="{{job}}",
         desc="A connection held across a slow remote call stays out of the pool for the whole call."), 12, 8)
b.add(ts("Connection timeouts", f"sum by (job) (rate(hikaricp_connections_timeout_total{{{JOB}}}[1m]))",
         unit="ops", legend="{{job}}"), 12, 8)
b.row("Tomcat")
b.add(ts("Request threads",
         (f"sum by (job) (tomcat_threads_busy_threads{{{JOB}}})", "{{job}} busy"),
         (f"sum by (job) (tomcat_threads_current_threads{{{JOB}}})", "{{job}} current"),
         (f"max by (job) (tomcat_threads_config_max_threads{{{JOB}}})", "{{job}} max")), 12, 8)
b.add(ts("Active sessions / connections",
         f"sum by (job) (tomcat_connections_current_connections{{{JOB}}})", legend="{{job}} connections"), 12, 8)
b.row("JVM")
b.add(ts("Heap used", f'sum by (job) (jvm_memory_used_bytes{{{JOB}, area="heap"}})', unit="bytes",
         legend="{{job}}"), 8, 8)
b.add(ts("GC pause time per second", f"sum by (job) (rate(jvm_gc_pause_seconds_sum{{{JOB}}}[1m]))", unit="s",
         legend="{{job}}"), 8, 8)
b.add(ts("CPU", f"max by (job) (process_cpu_usage{{{JOB}}})", unit="percentunit", legend="{{job}}"), 8, 8)
b.add(ts("Live threads by state", f"sum by (job, state) (jvm_threads_states_threads{{{JOB}}})",
         legend="{{job}} {{state}}", stack=True), 24, 8)
job_var = [{"name": "job", "label": "Application", "type": "custom", "multi": True, "includeAll": True,
            "query": "transaction-service,api-gateway",
            "current": {"text": ["All"], "value": ["$__all"]},
            "options": []}]
(OUT / "lab-jvm.json").write_text(json.dumps(
    dashboard("finflow-lab-jvm", "FinFlow Lab - JVM, connection pool and threads", b, job_var, ANNOTATIONS),
    indent=2) + "\n")

# ---------------------------------------------------------------------------
# Logs
# ---------------------------------------------------------------------------
b = Board()
b.add({"type": "timeseries", "title": "Log lines per level", "datasource": LOKI,
       "targets": [{"refId": "A", "datasource": LOKI,
                    "expr": 'sum by (level) (count_over_time({service=~"$service"} | level=~".+" [1m]))',
                    "legendFormat": "{{level}}"}],
       "fieldConfig": {"defaults": {"custom": {"drawStyle": "bars", "fillOpacity": 60,
                                               "stacking": {"mode": "normal"}}}, "overrides": []},
       "options": {"legend": {"displayMode": "list", "placement": "bottom"}}}, 24, 7)
b.add({"type": "logs", "title": "Log lines", "datasource": LOKI,
       "description": "Filter by text, trace id or correlation id. A traceId opens the trace in Tempo.",
       "targets": [{"refId": "A", "datasource": LOKI,
                    "expr": '{service=~"$service"} |= "$search"'}],
       "options": {"showTime": True, "wrapLogMessage": True, "sortOrder": "Descending",
                   "enableLogDetails": True, "dedupStrategy": "none"}}, 24, 20)
log_vars = [
    {"name": "service", "label": "Service", "type": "custom", "multi": True, "includeAll": True,
     "query": "transaction-service,api-gateway,kafka,postgres,keycloak,toxiproxy",
     "current": {"text": ["transaction-service", "api-gateway"],
                 "value": ["transaction-service", "api-gateway"]}, "options": []},
    {"name": "search", "label": "Text, traceId or correlationId", "type": "textbox", "query": "",
     "current": {"text": "", "value": ""}},
]
(OUT / "lab-logs.json").write_text(json.dumps(
    dashboard("finflow-lab-logs", "FinFlow Lab - logs", b, log_vars, ANNOTATIONS, time_from="now-15m"),
    indent=2) + "\n")

# ---------------------------------------------------------------------------
# Transfer finder (case 10): everything known about one money movement
# ---------------------------------------------------------------------------
TEMPO = {"type": "tempo", "uid": "tempo"}
b = Board()
b.add({"type": "text", "title": "How to read this",
       "options": {"mode": "markdown", "content":
           "Paste a transfer, withdrawal or external transfer id. The trace is found by the span attribute "
           "`finflow.journal.id` that the ledger sets; the logs by the id in their text. With propagation "
           "intact one trace runs from the gateway through the outbox publication, the Kafka consumer and the "
           "bank call, and every log line carries the same correlationId."}}, 24, 4)
b.add({"type": "table", "title": "Traces with this id", "datasource": TEMPO,
       "targets": [{"refId": "A", "datasource": TEMPO, "queryType": "traceql", "limit": 20,
                    "query": '{ span.finflow.journal.id = "$id" }'}],
       "options": {"showHeader": True}}, 24, 7)
b.add({"type": "logs", "title": "Log lines with this id", "datasource": LOKI,
       "targets": [{"refId": "A", "datasource": LOKI, "expr": '{service=~".+"} |= "$id"'}],
       "options": {"showTime": True, "wrapLogMessage": True, "sortOrder": "Ascending",
                   "enableLogDetails": True, "dedupStrategy": "none"}}, 24, 16)
b.add({"type": "timeseries", "title": "Unfinished sagas: oldest age", "datasource": PROM,
       "targets": targets(("max(finflow_saga_oldest_pending_age_seconds)", "oldest unfinished saga")),
       "fieldConfig": {"defaults": {"unit": "s", "min": 0}, "overrides": []}}, 12, 8)
b.add(ts("Sagas by state", "max by (state) (finflow_saga_instances)", legend="{{state}}"), 12, 8)
finder_vars = [{"name": "id", "label": "Transfer / journal id", "type": "textbox", "query": "",
                "current": {"text": "", "value": ""}}]
(OUT / "lab-transfer-finder.json").write_text(json.dumps(
    dashboard("finflow-lab-transfer-finder", "FinFlow Lab - transfer finder", b, finder_vars, ANNOTATIONS,
              time_from="now-1h"), indent=2) + "\n")

# ---------------------------------------------------------------------------
# One dashboard per case of the guide: its breakpoints over time, its damage
# invariants, and the technical panels where its failure shows. The lab
# console embeds these panels on each case page (panels.js, written below).
# ---------------------------------------------------------------------------
HTTP_RATE = 'sum by (status) (rate(http_server_requests_seconds_count{{job="transaction-service", uri="{uri}"}}[1m]))'
HTTP_P95 = ('histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket'
            '{{job="transaction-service", uri="{uri}"}}[1m])))')


def case_header(board, number):
    board.add({"type": "state-timeline", "title": f"Case {number}: breakpoints switched on", "datasource": PROM,
               "targets": targets((f'max by (breakpoint) (finflow_lab_breakpoint_active{{case="{number}"}})',
                                   "{{breakpoint}}")),
               "fieldConfig": {"defaults": {"color": {"mode": "thresholds"},
                                            "thresholds": {"mode": "absolute", "steps": [
                                                {"color": "green", "value": None}, {"color": "red", "value": 1}]},
                                            "mappings": [{"type": "value", "options": {
                                                "0": {"text": "off"}, "1": {"text": "ON"}}}]},
                               "overrides": []},
               "options": {"showValue": "never", "mergeValues": True, "rowHeight": 0.8}}, 12, 8)
    board.add(ts(f"Case {number}: damage (0 = correct)",
                 (f'max by (invariant) (finflow_lab_invariant{{case="{number}"}})', "{{invariant}}"),
                 desc="Damage measured by the service since the last baseline."), 12, 8)


CASES = {
    1: ("Lost messages (outbox)", [
        ts("Outbox backlog", ("max(finflow_outbox_pending)", "pending"),
           ("max(finflow_outbox_oldest_pending_age_seconds)", "oldest pending (s)")),
        ts("Outbox publications per second", 'sum by (result) (rate(finflow_outbox_events_total[1m]))',
           unit="ops", legend="{{result}}"),
        ts("Kafka consumer lag", "sum by (consumergroup) (kafka_consumergroup_lag)", legend="{{consumergroup}}"),
        ts("Transfers per second", HTTP_RATE.format(uri="/transfers"), unit="reqps", legend="{{status}}"),
    ]),
    2: ("Duplicate messages and DLQ", [
        ts("Kafka consumer lag", "sum by (consumergroup, topic) (kafka_consumergroup_lag)",
           legend="{{consumergroup}} / {{topic}}"),
        ts("Messages sent to dead letter topics", 'sum by (topic) (increase(finflow_kafka_dead_letters_total[5m]))',
           legend="{{topic}}"),
        ts("Sagas by state", "max by (state) (finflow_saga_instances)", legend="{{state}}"),
        ts("Consumer group members", "sum by (consumergroup) (kafka_consumergroup_members)",
           legend="{{consumergroup}}"),
    ]),
    3: ("Sagas", [
        ts("Sagas by state", "max by (state) (finflow_saga_instances)", legend="{{state}}"),
        ts("Oldest unfinished saga", ("max(finflow_saga_oldest_pending_age_seconds)", "age"), unit="s"),
        ts("External transfers per second", HTTP_RATE.format(uri="/external-transfers"), unit="reqps",
           legend="{{status}}"),
        ts("Outbox backlog", ("max(finflow_outbox_pending)", "pending")),
    ]),
    4: ("API idempotency", [
        ts("Withdrawals by status", HTTP_RATE.format(uri="/accounts/{accountId}/withdrawals"), unit="reqps",
           legend="{{status}}", desc="409 = original still running, 422 = key reused with another body."),
        ts("Withdrawal p95", (HTTP_P95.format(uri="/accounts/{accountId}/withdrawals"), "p95"), unit="s"),
        ts("External transfers by status", HTTP_RATE.format(uri="/external-transfers"), unit="reqps",
           legend="{{status}}"),
        ts("Console retries (withdrawal-retry)", 'sum by (outcome) (rate(lab_traffic_requests_total{action="withdrawal-retry"}[1m]))',
           unit="reqps", legend="{{outcome}}"),
    ]),
    5: ("Concurrency and locking", [
        ts("PostgreSQL locks by mode", 'sum by (mode) (pg_locks_count{datname="finflow"})', legend="{{mode}}"),
        ts("Deadlocks (per 5 min)", ('increase(pg_stat_database_deadlocks{datname="finflow"}[5m])', "deadlocks")),
        ts("Withdrawals by status", HTTP_RATE.format(uri="/accounts/{accountId}/withdrawals"), unit="reqps",
           legend="{{status}}"),
        ts("Transfers by status", HTTP_RATE.format(uri="/transfers"), unit="reqps", legend="{{status}}"),
    ]),
    6: ("Ledger and reconciliation", [
        ts("Accounts that disagree with the ledger", ("max(finflow_ledger_discrepancies)", "discrepancies")),
        ts("Unbalanced journals", ("max(finflow_ledger_unbalanced_journals)", "unbalanced")),
        ts("Transfers and withdrawals", (f'sum(rate(http_server_requests_seconds_count{{job="transaction-service", uri=~"/transfers|/accounts/{{accountId}}/withdrawals", status="201"}}[1m]))', "money moves/s"),
           unit="ops"),
        ts("Firing ledger alert", ('max(ALERTS{alertname="LedgerDiscrepancies", alertstate="firing"}) or vector(0)', "firing")),
    ]),
    7: ("Resilience", [
        ts("Database connections (Hikari)",
           ('max(hikaricp_connections_active{job="transaction-service"})', "active"),
           ('max(hikaricp_connections_pending{job="transaction-service"})', "waiting"),
           ('max(hikaricp_connections_max{job="transaction-service"})', "max")),
        ts("p95: deposits vs transfers",
           (HTTP_P95.format(uri="/deposits"), "deposits (call Stripe)"),
           (HTTP_P95.format(uri="/transfers"), "transfers (do not)"), unit="s"),
        ts("Stripe circuit breaker (1 = state)", 'max by (state) (resilience4j_circuitbreaker_state{name="stripe-checkout"}) > 0',
           legend="{{state}}"),
        ts("Tomcat busy threads", ('max(tomcat_threads_busy_threads{job="transaction-service"})', "busy")),
    ]),
    8: ("Webhooks", [
        ts("Bank webhooks by status", HTTP_RATE.format(uri="/webhooks/bank"), unit="reqps", legend="{{status}}",
           desc="400 = signature rejected."),
        ts("Sagas by state", "max by (state) (finflow_saga_instances)", legend="{{state}}"),
        ts("Stripe webhooks by status", HTTP_RATE.format(uri="/webhooks/stripe"), unit="reqps", legend="{{status}}"),
        ts("Oldest unfinished saga", ("max(finflow_saga_oldest_pending_age_seconds)", "age"), unit="s"),
    ]),
    9: ("Performance", [
        ts("Movements p95", (HTTP_P95.format(uri="/accounts/{accountId}/movements"), "p95"), unit="s"),
        ts("Movements per second", HTTP_RATE.format(uri="/accounts/{accountId}/movements"), unit="reqps",
           legend="{{status}}"),
        ts("Top queries by time (5 min)",
           'topk(5, sum by (query) (rate(pg_stat_statements_seconds_total{datname="finflow"}[5m])))',
           unit="s", legend="{{query}}"),
        ts("Redis cache hit ratio",
           ("rate(redis_keyspace_hits_total[1m]) / (rate(redis_keyspace_hits_total[1m]) + rate(redis_keyspace_misses_total[1m]))",
            "hit ratio"), unit="percentunit"),
    ]),
    10: ("Observability", [
        {"type": "timeseries", "title": "Service log lines with and without correlation id", "datasource": LOKI,
         "targets": [{"refId": "A", "datasource": LOKI, "legendFormat": "with correlationId",
                      "expr": 'sum(count_over_time({service="transaction-service"} | correlationId!="" [1m]))'},
                     {"refId": "B", "datasource": LOKI, "legendFormat": "without",
                      "expr": 'sum(count_over_time({service="transaction-service", level=~".+"} | correlationId="" [1m]))'}],
         "fieldConfig": {"defaults": {"min": 0}, "overrides": []}},
        ts("Outbox publications per second", 'sum by (result) (rate(finflow_outbox_events_total[1m]))',
           unit="ops", legend="{{result}}"),
        ts("Oldest unfinished saga", ("max(finflow_saga_oldest_pending_age_seconds)", "age"), unit="s"),
        ts("Firing alerts", ('count(ALERTS{alertstate="firing"}) or vector(0)', "firing")),
    ]),
}

case_panels = {}
for number, (title, panels) in CASES.items():
    b = Board()
    case_header(b, number)
    for panel in panels:
        b.add(panel, 12, 8)
    uid = f"finflow-lab-case-{number:02d}"
    (OUT / f"lab-case-{number:02d}.json").write_text(json.dumps(
        dashboard(uid, f"FinFlow Lab - case {number}: {title}", b, annotations=ANNOTATIONS), indent=2) + "\n")
    case_panels[number] = {"dashboard": uid, "panels": [p["id"] for p in b.panels]}

console_panels = OUT.parents[3] / "lab-console" / "src" / "main" / "resources" / "static" / "panels.js"
console_panels.write_text(
    "// Generated by observability/grafana/lab/generate_dashboards.py: the Grafana\n"
    "// panels each case page embeds (its case dashboard), by case number.\n"
    "export const CASE_PANELS = " + json.dumps(
        {"default": {"dashboard": "finflow-lab-control", "panels": [3, 4, 8, 9, 10, 11]},
         **{str(k): v for k, v in case_panels.items()}}, indent=2) + ";\n", encoding="utf-8")
