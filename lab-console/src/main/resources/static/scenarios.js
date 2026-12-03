// Guided scenarios: list, run, and follow a run live over Server-Sent Events.
import { api, el, showError } from './app.js';

function renderRun(run) {
  const log = el('div', { class: 'log' }, run.lines.map((line) => el('div', {
    class: line.startsWith('DAÑO') || line.startsWith('ERROR') ? 'bad' : line.startsWith('OK') ? 'good' : '',
  }, line)));
  const verdict = {
    RUNNING: 'Corriendo…',
    CORRECT: 'Sin daño: el sistema se comportó correctamente con los breakpoints actuales.',
    DAMAGED: 'Daño observado: es la falla que describe el caso.',
    ERROR: 'El escenario no pudo completarse (¿el stack está arriba?).',
  }[run.status];
  return el('div', {},
    el('p', {}, el('span', { class: `pill ${run.status}` }, run.status), ' ', run.title, ' · ', verdict),
    log);
}

/** Lists the scenarios of one case (`only`), with a Run button and the live log. */
export async function mountScenarios(container, { only }) {
  let scenarios;
  try {
    scenarios = (await api('/api/scenarios')).filter((s) => s.labCase === only);
  } catch (e) {
    showError(container, e);
    return;
  }
  if (scenarios.length === 0) {
    container.replaceChildren(el('p', { class: 'muted' }, 'Este caso todavía no tiene escenarios.'));
    return;
  }
  const output = el('div', { 'aria-live': 'polite' });
  const ids = new Set(scenarios.map((s) => s.id));
  container.replaceChildren(
    ...scenarios.map((s) => el('div', { style: 'margin-bottom:12px' },
      el('h3', {}, s.title),
      el('p', { class: 'muted' }, s.description),
      s.brokenPreset ? el('p', { class: 'muted' }, 'Para ver el daño: cargá el preset ', el('code', {}, s.brokenPreset),
        '. Para ver el arreglo: Reset.') : null,
      el('button', {
        class: 'primary',
        onclick: async () => {
          try { await api(`/api/scenarios/${s.id}/run`, { method: 'POST' }); } catch (e) { alert(e.message); }
        },
      }, 'Correr escenario'))),
    output);

  const events = new EventSource('/api/scenarios/events');
  events.addEventListener('run', (event) => {
    const run = JSON.parse(event.data);
    if (ids.has(run.scenarioId)) output.replaceChildren(renderRun(run));
  });
}
