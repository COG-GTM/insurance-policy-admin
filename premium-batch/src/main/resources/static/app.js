(function () {
  'use strict';

  // ---------------------------------------------------------------------------
  // MOCK SWITCH (temporary, PAR-39 subagent B). Delete this block and the two
  // `if (USE_MOCK)` branches below once the Spring Boot API is integrated.
  // In mock mode, add `?empty=1` to the URL to preview the empty state.
  const USE_MOCK = true;
  const MOCK_URL = 'mock/latest-run.json';
  let mockHasRun = !new URLSearchParams(window.location.search).has('empty');
  // ---------------------------------------------------------------------------

  const API = 'api/v1/premium-batch/runs';

  const money = new Intl.NumberFormat('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  const count = new Intl.NumberFormat('en-US');
  const fmtMoney = (v) => money.format(Number(v));
  const fmtFactor = (v) => Number(v).toFixed(4);

  const $ = (id) => document.getElementById(id);

  async function fetchLatest() {
    if (USE_MOCK) {
      if (!mockHasRun) return null;
      const res = await fetch(MOCK_URL, { cache: 'no-store' });
      if (!res.ok) throw new Error('Mock data unavailable (HTTP ' + res.status + ')');
      return res.json();
    }
    const res = await fetch(API + '/latest', { headers: { Accept: 'application/json' }, cache: 'no-store' });
    if (res.status === 404) return null;
    if (!res.ok) throw new Error('GET runs/latest returned HTTP ' + res.status);
    return res.json();
  }

  async function runBatch() {
    if (USE_MOCK) {
      await new Promise((r) => setTimeout(r, 600));
      mockHasRun = true;
      const res = await fetch(MOCK_URL, { cache: 'no-store' });
      return res.json();
    }
    const res = await fetch(API, { method: 'POST', headers: { Accept: 'application/json' } });
    if (!res.ok) throw new Error('POST runs returned HTTP ' + res.status);
    return res.json();
  }

  function cell(text, cls) {
    const td = document.createElement('td');
    td.textContent = text;
    if (cls) td.className = cls;
    return td;
  }

  function sum(rows, key) {
    return rows.reduce((acc, r) => acc + Math.round(Number(r[key]) * 100), 0) / 100;
  }

  function renderRun(run) {
    $('loading').hidden = true;
    $('empty-state').hidden = true;
    $('run-view').hidden = false;
    $('report-link').hidden = false;
    $('run-btn').hidden = false;

    $('run-id').textContent = run.runId;
    $('run-date').textContent = run.runDate;
    const badge = $('run-status');
    badge.textContent = run.status;
    badge.className = 'badge ' + (run.status === 'COMPLETED' ? 'badge-ok' : 'badge-warn');

    $('stat-read').textContent = count.format(run.policiesRead);
    $('stat-updated').textContent = count.format(run.policiesUpdated);
    const errors = $('stat-errors');
    errors.textContent = count.format(run.policiesError);
    errors.classList.toggle('text-warn', run.policiesError > 0);
    const rc = $('stat-rc');
    rc.textContent = String(run.returnCode);
    rc.classList.toggle('text-warn', run.returnCode !== 0);
    $('stat-total').textContent = fmtMoney(run.totalFinalPremium);

    const rows = run.results || [];
    $('results-count').textContent = rows.length + (rows.length === 1 ? ' policy' : ' policies');

    const body = $('results-body');
    body.replaceChildren();
    rows.forEach((r) => {
      const tr = document.createElement('tr');
      tr.append(
        cell(r.policyNumber, 'mono'),
        cell(r.policyType, 'type'),
        cell(fmtMoney(r.basePremium), 'num'),
        cell(fmtFactor(r.territoryFactor), 'num'),
        cell(fmtFactor(r.classFactor), 'num'),
        cell(fmtFactor(r.experienceMod), 'num'),
        cell(fmtMoney(r.taxAmount), 'num'),
        cell(fmtMoney(r.surcharge), 'num'),
        cell(fmtMoney(r.finalPremium), 'num strong')
      );
      body.appendChild(tr);
    });

    const foot = $('results-foot');
    foot.replaceChildren();
    const tr = document.createElement('tr');
    const label = cell('Total', '');
    label.colSpan = 2;
    tr.append(
      label,
      cell(fmtMoney(sum(rows, 'basePremium')), 'num'),
      cell('', 'num'),
      cell('', 'num'),
      cell('', 'num'),
      cell(fmtMoney(sum(rows, 'taxAmount')), 'num'),
      cell(fmtMoney(sum(rows, 'surcharge')), 'num'),
      cell(fmtMoney(run.totalFinalPremium), 'num strong')
    );
    foot.appendChild(tr);
  }

  function renderEmpty() {
    $('loading').hidden = true;
    $('run-view').hidden = true;
    $('report-link').hidden = true;
    $('run-btn').hidden = true;
    $('empty-state').hidden = false;
  }

  function showError(msg) {
    $('error-text').textContent = msg;
    $('error-banner').hidden = false;
  }

  function hideError() {
    $('error-banner').hidden = true;
  }

  function setBusy(busy) {
    [$('run-btn'), $('empty-run-btn')].forEach((btn) => {
      btn.disabled = busy;
      btn.classList.toggle('is-busy', busy);
      btn.querySelector('.btn-label').textContent = busy ? 'Running\u2026' : 'Run premium batch';
    });
  }

  async function refresh() {
    const run = await fetchLatest();
    if (run) renderRun(run); else renderEmpty();
  }

  async function onRun() {
    hideError();
    setBusy(true);
    try {
      await runBatch();
      await refresh();
    } catch (e) {
      showError(e && e.message ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  }

  $('run-btn').addEventListener('click', onRun);
  $('empty-run-btn').addEventListener('click', onRun);
  $('error-dismiss').addEventListener('click', hideError);

  refresh().catch((e) => {
    renderEmpty();
    showError(e && e.message ? e.message : String(e));
  });
})();
