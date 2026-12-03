// Grafana panels embedded on each case page: dashboard uid and panel ids.
// Until a case has its own dashboard it shows the lab-control panels:
// active breakpoints, damage invariants, requests, p95 and statuses.
export const CASE_PANELS = {
  default: { dashboard: 'finflow-lab-control', panels: [3, 4, 8, 9, 10, 11] },
  // Case 1: outbox backlog, Kafka lag and requests.
  1: { dashboard: 'finflow-lab-control', panels: [3, 4, 14, 13, 8, 10] },
  // Case 2: Kafka lag (a blocked partition), statuses and requests.
  2: { dashboard: 'finflow-lab-control', panels: [3, 4, 13, 14, 8, 10] },
  // Case 3: sagas by state (lab-control has none yet), requests and outbox.
  3: { dashboard: 'finflow-lab-control', panels: [3, 4, 14, 8, 10, 13] },
  // Case 4: statuses (409 and 422 for retries), latency and requests.
  4: { dashboard: 'finflow-lab-control', panels: [3, 4, 10, 9, 8, 11] },
  // Case 5: locks by mode, connection pool and the statuses of the losers.
  5: { dashboard: 'finflow-lab-control', panels: [3, 4, 12, 11, 10, 9] },
  // Case 7: Hikari pool, latency, statuses, circuit breakers and Tomcat threads.
  7: { dashboard: 'finflow-lab-control', panels: [3, 11, 9, 10, 15, 16] },
  // Case 9: latency by endpoint (the movements page), requests and pool.
  9: { dashboard: 'finflow-lab-control', panels: [3, 4, 9, 8, 11, 12] },
  // Case 10: requests and statuses; the trace itself is in Tempo, the logs in the logs dashboard.
  10: { dashboard: 'finflow-lab-control', panels: [3, 4, 8, 10, 14, 13] },
};
