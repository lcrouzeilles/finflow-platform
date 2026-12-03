// Grafana panels embedded on each case page: dashboard uid and panel ids.
// Until a case has its own dashboard it shows the lab-control panels:
// active breakpoints, damage invariants, requests, p95 and statuses.
export const CASE_PANELS = {
  default: { dashboard: 'finflow-lab-control', panels: [3, 4, 8, 9, 10, 11] },
};
