// Shared code of the console pages: API calls, breakpoint switches,
// presets, invariants, live pulse and background traffic.
import { GUIDE } from './guide.js';

export { GUIDE };

export async function api(path, options = {}) {
  const init = { headers: { 'Content-Type': 'application/json' }, ...options };
  if (init.body && typeof init.body !== 'string') init.body = JSON.stringify(init.body);
  const res = await fetch(path, init);
  const text = await res.text();
  const body = text ? JSON.parse(text) : null;
  if (!res.ok) {
    const message = body?.detail || body?.message || body?.error || res.statusText;
    throw new Error(`${res.status}: ${message}`);
  }
  return body;
}

export function el(tag, attrs = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(attrs)) {
    if (value === null || value === undefined || value === false) continue;
    if (key.startsWith('on')) node.addEventListener(key.slice(2), value);
    else if (key === 'html') node.innerHTML = value;
    else node.setAttribute(key, value === true ? '' : value);
  }
  for (const child of children.flat()) {
    if (child === null || child === undefined) continue;
    node.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  return node;
}

export function caseTitle(number) {
  if (number === 0) return 'General';
  const c = GUIDE.find((g) => g.number === number);
  return c ? c.summary?.case || c.title : `Caso ${number}`;
}

export function showError(container, error) {
  container.replaceChildren(el('p', { class: 'error' }, error.message || String(error)));
}

// ---------------------------------------------------------------------------
// Breakpoints
// ---------------------------------------------------------------------------

function switchControl(bp, set) {
  switch (bp.kind) {
    case 'TOGGLE': {
      const on = bp.value === 'on';
      return el('button', {
        class: 'switch', role: 'switch', 'aria-checked': String(on), 'aria-label': bp.id,
        onclick: () => set(on ? 'off' : 'on'),
      });
    }
    case 'SELECT': {
      const select = el('select', { 'aria-label': bp.id, onchange: (e) => set(e.target.value) },
        bp.options.map((o) => el('option', { value: o, selected: o === bp.value },
          o === bp.fixedValue ? `${o} (prod)` : o)));
      return select;
    }
    case 'SLIDER': {
      const output = el('span', { class: 'value' }, `${bp.value} ms`);
      const range = el('input', {
        type: 'range', min: bp.min, max: bp.max, step: Math.max(1, Math.round(bp.max / 100)), value: bp.value,
        'aria-label': bp.id,
        oninput: (e) => { output.textContent = `${e.target.value} ms`; },
        onchange: (e) => set(e.target.value),
      });
      return el('span', { class: 'control' }, range, output);
    }
    default:
      return el('span', {}, bp.value);
  }
}

/**
 * Renders the switches grouped by case into `container`. `only` limits it
 * to one case. Refreshes every few seconds so changes made elsewhere (a
 * preset, Grafana, another tab) show up.
 */
export function mountBreakpoints(container, { only = null, onChange = () => {} } = {}) {
  let busy = false;
  async function render() {
    if (busy) return;
    let breakpoints;
    try {
      breakpoints = await api('/api/breakpoints');
    } catch (e) {
      showError(container, e);
      return;
    }
    const byCase = new Map();
    for (const bp of breakpoints) {
      if (only !== null && bp.labCase !== only) continue;
      if (!byCase.has(bp.labCase)) byCase.set(bp.labCase, []);
      byCase.get(bp.labCase).push(bp);
    }
    if (byCase.size === 0) {
      container.replaceChildren(el('p', { class: 'muted' }, 'Este caso todavía no tiene breakpoints.'));
      return;
    }
    const groups = [...byCase.entries()].sort((a, b) => a[0] - b[0]).map(([n, list]) => el('section',
      { class: 'case-group' },
      only === null ? el('h3', {}, el('a', { href: `case.html?id=${n}`, target: '_top' }, `${n}. ${caseTitle(n)}`)) : null,
      list.map((bp) => el('div', { class: `bp${bp.active ? ' active' : ''}` },
        el('span', { class: 'id' }, bp.id),
        switchControl(bp, async (value) => {
          busy = true;
          try {
            await api(`/api/breakpoints/${encodeURIComponent(bp.id)}`, { method: 'PUT', body: { value } });
            onChange();
          } catch (e) {
            alert(e.message);
          } finally {
            busy = false;
            render();
          }
        }),
        el('span', { class: 'desc' }, bp.description)))));
    container.replaceChildren(...groups);
  }
  render();
  setInterval(render, 3000);
  return render;
}

export async function mountPresets(container, { only = null, onApplied = () => {} } = {}) {
  let presets;
  try {
    presets = await api('/api/presets');
  } catch (e) {
    showError(container, e);
    return;
  }
  if (only !== null) presets = presets.filter((p) => p.name.startsWith(`case-${only}-`));
  const select = el('select', { 'aria-label': 'Preset' },
    el('option', { value: '' }, presets.length ? 'Cargar un preset…' : 'Sin presets'),
    presets.map((p) => el('option', { value: p.name, title: p.description }, `${p.name}: ${p.description}`)));
  const apply = el('button', {
    onclick: async () => {
      if (!select.value) return;
      try { await api(`/api/presets/${select.value}`, { method: 'POST' }); onApplied(); } catch (e) { alert(e.message); }
    },
  }, 'Aplicar');
  const reset = el('button', {
    class: 'danger',
    onclick: async () => {
      try { await api('/api/reset', { method: 'POST' }); onApplied(); } catch (e) { alert(e.message); }
    },
  }, 'Reset: todo como en producción');
  container.replaceChildren(el('div', { class: 'toolbar' }, select, apply, reset));
}

// ---------------------------------------------------------------------------
// Invariants, pulse and traffic
// ---------------------------------------------------------------------------

export function mountInvariants(container, { only = null } = {}) {
  async function render() {
    let rows;
    try {
      rows = await api('/api/invariants');
    } catch (e) {
      showError(container, e);
      return;
    }
    if (only !== null) rows = rows.filter((r) => r.labCase === only);
    if (rows.length === 0) {
      container.replaceChildren(el('p', { class: 'muted' }, 'Sin invariantes todavía.'));
      return;
    }
    const baseline = el('button', {
      title: 'El daño queda en los datos aunque se apague el breakpoint. Esto toma los valores actuales como el nuevo cero.',
      onclick: async () => {
        try { await api('/api/invariants/baseline', { method: 'POST' }); render(); } catch (e) { alert(e.message); }
      },
    }, 'Dar por visto el daño actual');
    container.replaceChildren(el('table', {},
      el('thead', {}, el('tr', {}, el('th', {}, 'Caso'), el('th', {}, 'Invariante'), el('th', {}, 'Desde la línea base'))),
      el('tbody', {}, rows.map((r) => el('tr', { class: r.value > 0 ? 'bad' : '', title: `${r.description} (medido: ${r.raw}, línea base: ${r.baseline})` },
        el('td', {}, r.labCase), el('td', {}, r.name),
        el('td', { class: 'num' }, r.value === null ? '–' : r.value))))),
      el('div', { class: 'toolbar', style: 'margin-top:8px' }, baseline));
  }
  render();
  setInterval(render, 5000);
}

const PULSE_LABELS = {
  requestsPerSecond: ['req/s', (v) => v.toFixed(1)],
  p95Seconds: ['p95', (v) => `${Math.round(v * 1000)} ms`],
  errorRatio: ['errores 5xx', (v) => `${(v * 100).toFixed(1)} %`],
  connectionsWaiting: ['esperando conexión', (v) => v.toFixed(0)],
  outboxPending: ['outbox pendiente', (v) => v.toFixed(0)],
  consumerLag: ['lag de Kafka', (v) => v.toFixed(0)],
  breakpointsOn: ['breakpoints activos', (v) => v.toFixed(0)],
  firingAlerts: ['alertas', (v) => v.toFixed(0)],
};

export function mountPulse(container) {
  async function render() {
    try {
      const values = await api('/api/pulse');
      container.replaceChildren(el('div', { class: 'pulse' }, Object.entries(PULSE_LABELS).map(([key, [label, fmt]]) =>
        el('div', {}, el('b', {}, values[key] === null || values[key] === undefined ? '–' : fmt(values[key])),
          el('span', {}, label)))));
    } catch (e) {
      showError(container, e);
    }
  }
  render();
  setInterval(render, 3000);
}

export function mountTraffic(container, { compact = false } = {}) {
  async function send(body) {
    try { render(await api('/api/traffic', { method: 'POST', body })); } catch (e) { alert(e.message); }
  }
  function render(status) {
    const running = status.state === 'RUNNING' || status.state === 'PREPARING';
    const rate = el('input', { type: 'number', min: 1, max: 500, value: status.rate, style: 'width:80px', 'aria-label': 'req/s' });
    const parts = [
      el('span', { class: `pill ${status.state}` }, status.state),
      rate, el('span', { class: 'muted' }, 'req/s'),
      el('button', { class: running ? '' : 'primary', onclick: () => send({ running: true, rate: Number(rate.value) }) },
        running ? 'Ajustar' : 'Iniciar tráfico'),
      running ? el('button', { onclick: () => send({ running: false }) }, 'Detener') : null,
    ];
    const children = [el('div', { class: 'toolbar' }, parts)];
    if (status.error) children.push(el('p', { class: 'error' }, status.error));
    if (!compact) {
      const outcomes = Object.entries(status.outcomes);
      children.push(el('p', { class: 'muted' },
        `En vuelo: ${status.inFlight} · descartados por saturación: ${status.skipped} · mezcla: ${status.actions.join(', ')}`));
      for (const [action, message] of Object.entries(status.lastErrors || {})) {
        children.push(el('p', { class: 'error' }, `Último error de ${action}: ${message}`));
      }
      if (outcomes.length) {
        children.push(el('table', {}, el('tbody', {}, outcomes.map(([k, v]) => el('tr', {},
          el('td', {}, k), el('td', { class: 'num' }, v))))));
      }
    }
    container.replaceChildren(...children);
  }
  async function refresh() {
    try { render(await api('/api/traffic')); } catch (e) { showError(container, e); }
  }
  refresh();
  setInterval(refresh, 3000);
}

export async function grafanaUrl() {
  const config = await api('/api/config');
  return config.grafanaUrl;
}
