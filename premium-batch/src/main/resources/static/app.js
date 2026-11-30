(function () {
  'use strict';

  // ---- Data source switch -------------------------------------------------
  // true  = read static mock/latest-run.json (no backend needed).
  // false = call the premium-batch REST API under API_BASE.
  // To go live: set USE_MOCK = false and delete the mock/ directory.
  const USE_MOCK = true;
  const API_BASE = '/api/v1/premium-batch';
  const MOCK_URL = 'mock/latest-run.json';

  // Mock-only preview modes: ?mock=empty (no run yet), ?mock=fail (Run returns 500).
  const MOCK_MODE = new URLSearchParams(window.location.search).get('mock') || '';

  const usd = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', minimumFractionDigits: 2, maximumFractionDigits: 2 });
  const factor = new Intl.NumberFormat('en-US', { minimumFractionDigits: 4, maximumFractionDigits: 4 });
  const count = new Intl.NumberFormat('en-US');
  const percent = new Intl.NumberFormat('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

  const $ = (id) => document.getElementById(id);
  const tid = (name) => document.querySelector('[data-testid="' + name + '"]');

  const els = {
    runBtn: $('run-batch-btn'),
    reportLink: $('legacy-report-link'),
    banner: $('banner'),
    bannerText: $('banner-text'),
    loading: $('loading-state'),
    empty: $('empty-state'),
    runView: $('run-view'),
    sourceBadge: $('source-badge')
  };

  let mockHasRun = MOCK_MODE !== 'empty';
  let mockReportUrl = null;

  // ---- Data access --------------------------------------------------------
  class HttpError extends Error {
    constructor(status, message) { super(message); this.status = status; }
  }

  async function fetchJson(url, options) {
    const res = await fetch(url, Object.assign({ headers: { Accept: 'application/json' }, cache: 'no-store' }, options));
    if (res.status === 404) return null;
    if (!res.ok) {
      let detail = '';
      try { detail = (await res.text()).slice(0, 300); } catch (e) { /* ignore */ }
      throw new HttpError(res.status, 'HTTP ' + res.status + (res.statusText ? ' ' + res.statusText : '') + (detail ? ' — ' + detail : ''));
    }
    return res.json();
  }

  const delay = (ms) => new Promise((r) => setTimeout(r, ms));

  async function getLatestRun() {
    if (USE_MOCK) {
      if (!mockHasRun) return null;
      return fetchJson(MOCK_URL);
    }
    return fetchJson(API_BASE + '/runs/latest');
  }

  async function runBatch() {
    if (USE_MOCK) {
      await delay(1200);
      if (MOCK_MODE === 'fail') throw new HttpError(500, 'HTTP 500 Internal Server Error — simulated failure (?mock=fail)');
      mockHasRun = true;
      return fetchJson(MOCK_URL);
    }
    const run = await fetchJson(API_BASE + '/runs', { method: 'POST' });
    if (run === null) throw new HttpError(404, 'HTTP 404 — run endpoint not found');
    return run;
  }

  // ---- Rendering ----------------------------------------------------------
  const num = (v) => (typeof v === 'number' && isFinite(v) ? v : 0);
  const money = (v) => usd.format(num(v));
  const fac = (v) => factor.format(num(v));
  const pct = (v) => percent.format(num(v)) + '%';

  function fmtDateTime(iso) {
    if (!iso) return '—';
    const d = new Date(iso);
    if (isNaN(d.getTime())) return iso;
    return d.toLocaleString('en-US', { year: 'numeric', month: 'short', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', timeZoneName: 'short' });
  }

  function fmtDate(iso) {
    if (!iso) return '—';
    const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(iso);
    if (!m) return iso;
    return new Date(Date.UTC(+m[1], +m[2] - 1, +m[3])).toLocaleDateString('en-US', { year: 'numeric', month: 'short', day: '2-digit', timeZone: 'UTC' });
  }

  function el(tag, opts, children) {
    const node = document.createElement(tag);
    if (opts) {
      if (opts.className) node.className = opts.className;
      if (opts.text !== undefined) node.textContent = opts.text;
      if (opts.testid) node.setAttribute('data-testid', opts.testid);
      if (opts.title) node.title = opts.title;
    }
    (children || []).forEach((c) => node.appendChild(c));
    return node;
  }

  function setText(testid, value) { tid(testid).textContent = value; }

  function show(which) {
    els.loading.hidden = which !== 'loading';
    els.empty.hidden = which !== 'empty';
    els.runView.hidden = which !== 'run';
  }

  function setReportLink(run) {
    if (mockReportUrl) { URL.revokeObjectURL(mockReportUrl); mockReportUrl = null; }
    if (!run) {
      els.reportLink.classList.add('is-disabled');
      els.reportLink.setAttribute('aria-disabled', 'true');
      els.reportLink.title = 'No run yet';
      return;
    }
    els.reportLink.classList.remove('is-disabled');
    els.reportLink.removeAttribute('aria-disabled');
    els.reportLink.title = 'Open the 132-column PREMRPT spool as plain text';
    if (USE_MOCK) {
      mockReportUrl = URL.createObjectURL(new Blob([(run.reportLines || []).join('\n')], { type: 'text/plain' }));
      els.reportLink.href = mockReportUrl;
    } else {
      els.reportLink.href = API_BASE + '/runs/latest/report';
    }
  }

  function statusPill(node, status) {
    node.textContent = status === 'COMPLETED_WITH_WARNINGS' ? 'Completed with warnings' : status === 'COMPLETED' ? 'Completed' : (status || '—');
    node.className = 'pill ' + (status === 'COMPLETED' ? 'pill-ok' : status === 'COMPLETED_WITH_WARNINGS' ? 'pill-warn' : 'pill-neutral');
  }

  function renderRun(run) {
    setText('run-id', run.runId);
    setText('run-date', fmtDate(run.runDate));
    setText('run-started', fmtDateTime(run.startedAt));
    setText('run-completed', fmtDateTime(run.completedAt));
    statusPill(tid('run-status'), run.status);

    setText('kpi-policies-read', count.format(num(run.policiesRead)));
    setText('kpi-policies-updated', count.format(num(run.policiesUpdated)));
    setText('kpi-policies-error', count.format(num(run.policiesError)));
    setText('kpi-return-code', 'RC=' + num(run.returnCode));
    setText('kpi-total-premium', money(run.totalFinalPremium));
    $('card-policies-error').classList.toggle('card-alert', num(run.policiesError) > 0);
    $('card-return-code').classList.toggle('card-alert', num(run.returnCode) !== 0);
    $('card-return-code').classList.toggle('card-ok', num(run.returnCode) === 0);

    const results = Array.isArray(run.results) ? run.results : [];
    const body = $('results-body');
    body.replaceChildren();
    let tBase = 0, tTax = 0, tSur = 0, tFinal = 0;
    results.forEach((r) => {
      tBase += num(r.basePremium); tTax += num(r.taxAmount); tSur += num(r.surcharge); tFinal += num(r.finalPremium);
      const isErr = r.status === 'ERROR';
      const tr = el('tr', { className: isErr ? 'row-error' : '', testid: 'result-row' }, [
        el('td', { className: 'mono', text: r.policyNumber, testid: 'cell-policy' }),
        el('td', {}, [el('span', { className: 'type-tag', text: r.policyType })]),
        el('td', { className: 'num', text: money(r.basePremium) }),
        el('td', { className: 'num', text: fac(r.territoryFactor) }),
        el('td', { className: 'num', text: fac(r.classFactor) }),
        el('td', { className: 'num', text: fac(r.experienceMod) }),
        el('td', { className: 'num', text: fac(r.scheduleMod) }),
        el('td', { className: 'num', text: pct(r.discountPct) }),
        el('td', { className: 'num', text: money(r.taxAmount) }),
        el('td', { className: 'num', text: money(r.surcharge) }),
        el('td', { className: 'num strong', text: money(r.finalPremium), testid: 'cell-final' }),
        el('td', { className: 'mono', text: r.installmentCode }),
        el('td', {}, [el('span', { className: 'pill ' + (isErr ? 'pill-err' : 'pill-ok'), text: isErr ? 'Error' : 'Updated' })])
      ]);
      body.appendChild(tr);
    });
    if (!results.length) {
      const td = el('td', { className: 'muted center', text: 'No active policies were read in this run.' });
      td.colSpan = 13;
      body.appendChild(el('tr', {}, [td]));
    }
    setText('total-base', money(tBase));
    setText('total-tax', money(tTax));
    setText('total-surcharge', money(tSur));
    setText('total-final', money(tFinal));
    setText('results-count', results.length + (results.length === 1 ? ' policy' : ' policies'));

    const errors = Array.isArray(run.errors) ? run.errors : [];
    const list = $('error-list');
    list.replaceChildren();
    errors.forEach((e) => {
      list.appendChild(el('li', { className: 'error-item', testid: 'error-item' }, [
        el('span', { className: 'mono strong', text: e.policyNumber }),
        e.sqlState ? el('span', { className: 'sqlstate mono', text: 'SQLSTATE ' + e.sqlState }) : el('span'),
        el('span', { className: 'error-msg', text: e.message })
      ]));
    });
    $('no-errors').hidden = errors.length > 0;
    list.hidden = errors.length === 0;
    setText('errors-count', errors.length ? errors.length + (errors.length === 1 ? ' error' : ' errors') : '');
    $('errors-panel').classList.toggle('panel-alert', errors.length > 0);

    $('report-lines').textContent = (run.reportLines || []).join('\n');
  }

  // ---- UI state -----------------------------------------------------------
  function showBanner(message) {
    els.bannerText.textContent = message;
    els.banner.hidden = false;
  }
  function hideBanner() { els.banner.hidden = true; }

  function setRunning(running) {
    els.runBtn.disabled = running;
    els.runBtn.classList.toggle('is-busy', running);
    els.runBtn.setAttribute('aria-busy', String(running));
    els.runBtn.querySelector('.btn-label').textContent = running ? 'Running batch…' : 'Run premium batch';
  }

  async function refresh() {
    try {
      const run = await getLatestRun();
      setReportLink(run);
      if (!run) { show('empty'); return; }
      renderRun(run);
      show('run');
    } catch (err) {
      show('empty');
      setReportLink(null);
      showBanner('Could not load the latest run: ' + err.message);
    }
  }

  async function onRunClick() {
    hideBanner();
    setRunning(true);
    try {
      await runBatch();
      await refresh();
    } catch (err) {
      showBanner('Premium batch run failed: ' + err.message);
    } finally {
      setRunning(false);
    }
  }

  els.runBtn.addEventListener('click', onRunClick);
  $('banner-close').addEventListener('click', hideBanner);
  els.reportLink.addEventListener('click', (e) => {
    if (els.reportLink.getAttribute('aria-disabled') === 'true') e.preventDefault();
  });

  if (USE_MOCK) {
    els.sourceBadge.textContent = 'Mock data' + (MOCK_MODE ? ' · ' + MOCK_MODE : '');
    els.sourceBadge.hidden = false;
  }

  show('loading');
  refresh();
})();
