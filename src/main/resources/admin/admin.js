'use strict';

/*
 * Bloomit admin panel. Plain JavaScript, no external library.
 * Every value from the server is written with textContent (never innerHTML), so no data can run as code.
 * The session lives in an HttpOnly cookie the script can't read; the CSRF token of the session is kept in memory only.
 */

(() => {
  const app = document.getElementById('app');
  const toasts = document.getElementById('toasts');

  const state = {
    session: null,
    idleDeadline: 0,
    route: 'dashboard',
    refreshTimer: null,
    clockTimer: null,
    users: { q: '', filter: 'all', page: 1 },
    grantDuration: '1y',
  };

  const NF = new Intl.NumberFormat('fr-FR');
  const DATE = new Intl.DateTimeFormat('fr-FR', { dateStyle: 'medium', timeStyle: 'short' });
  const DAY = new Intl.DateTimeFormat('fr-FR', { day: '2-digit', month: '2-digit' });
  const RELATIVE = new Intl.RelativeTimeFormat('fr', { numeric: 'auto' });

  const MESSAGES = {
    already_paying: 'Ce compte a déjà un abonnement Google Play actif.',
    google_play_subscription: 'Abonnement Google Play : à annuler ou rembourser dans la Play Console.',
    not_premium: "Ce compte n'a pas d'abonnement.",
    user_not_found: "Ce compte n'existe plus.",
    invalid_duration: 'Durée invalide.',
  };

  const PROVIDERS = { email: 'E-mail', google: 'Google' };
  const SOURCES = { google_play: 'Google Play', admin: 'Offert (admin)', dev: 'Test (dev-grant)' };
  const HABITS = {
    steps: 'Marche', water: 'Eau', nutrition: 'Alimentation', sleep: 'Sommeil', fasting: 'Jeûne', breathing: 'Cohérence cardiaque',
  };
  const ACTIONS = {
    login: 'Connexion', login_failed: 'Connexion refusée', logout: 'Déconnexion',
    premium_granted: 'Premium offert', premium_removed: 'Premium retiré', sessions_revoked: 'Sessions fermées',
    user_deleted: 'Compte supprimé', delete_refused: 'Suppression refusée',
    admin_account_reset: 'Compte admin créé ou réinitialisé', admin_account_disable: 'Compte admin désactivé',
    admin_account_enable: 'Compte admin réactivé',
  };
  const DURATIONS = [['1m', '1 mois'], ['3m', '3 mois'], ['6m', '6 mois'], ['1y', '1 an'], ['forever', 'Illimité']];
  const ANSWERS = {
    occasional: 'Marcheur occasionnel', regular: 'Marcheur régulier', hiker: 'Randonneur', sporty: 'Marcheur sportif',
    daily: 'Tous les jours', three_to_five: '3 à 5 fois par semaine', one_to_two: '1 à 2 fois par semaine', rarely: 'Rarement',
    lose_weight: 'Perdre du poids', stay_active: 'Rester actif', endurance: 'Améliorer son endurance', less_stress: 'Réduire son stress',
    beginner: 'Débutant', intermediate: 'Intermédiaire', advanced: 'Avancé',
  };
  const TREES = {
    oak: 'Chêne', cherry: 'Cerisier', maple: 'Érable', jacaranda: 'Jacaranda',
    meadow: 'Prairie', mountain: 'Montagne', seaside: 'Bord de mer', forest: 'Forêt', winter: 'Hiver',
  };

  // ---------- DOM helpers ----------

  function h(tag, attrs, ...children) {
    const el = document.createElement(tag);
    if (attrs) {
      for (const [key, value] of Object.entries(attrs)) {
        if (value === null || value === undefined || value === false) continue;
        if (key === 'class') el.className = value;
        else if (key.startsWith('on') && typeof value === 'function') el.addEventListener(key.slice(2), value);
        else if (key === 'dataset') Object.assign(el.dataset, value);
        else el.setAttribute(key, value === true ? '' : String(value));
      }
    }
    append(el, children);
    return el;
  }

  function append(el, children) {
    for (const child of children.flat(Infinity)) {
      if (child === null || child === undefined || child === false) continue;
      el.appendChild(child instanceof Node ? child : document.createTextNode(String(child)));
    }
    return el;
  }

  const SVG_NS = 'http://www.w3.org/2000/svg';
  function s(tag, attrs, ...children) {
    const el = document.createElementNS(SVG_NS, tag);
    for (const [key, value] of Object.entries(attrs || {})) el.setAttribute(key, String(value));
    for (const child of children) el.appendChild(typeof child === 'string' ? document.createTextNode(child) : child);
    return el;
  }

  function icon(paths) {
    return s('svg', { viewBox: '0 0 24 24', fill: 'none', stroke: 'currentColor', 'stroke-width': 2, 'stroke-linecap': 'round', 'stroke-linejoin': 'round' },
      ...paths.map((d) => s('path', { d })));
  }

  const ICONS = {
    dashboard: ['M3 13h8V3H3z', 'M13 21h8V11h-8z', 'M3 21h8v-6H3z', 'M13 3v6h8V3z'],
    users: ['M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2', 'M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8', 'M22 21v-2a4 4 0 0 0-3-3.87', 'M16 3.13a4 4 0 0 1 0 7.75'],
    server: ['M2 4h20v6H2z', 'M2 14h20v6H2z', 'M6 7h.01', 'M6 17h.01'],
    services: ['M22 12h-4l-3 9L9 3l-3 9H2'],
    audit: ['M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z', 'M14 2v6h6', 'M8 13h8', 'M8 17h8'],
  };

  function leaf() {
    return s('svg', { viewBox: '0 0 32 32' }, s('path', { d: 'M7 25c0-11 7-17 18-17 0 11-6 18-17 18l-1-1z', fill: '#689D1C' }),
      s('path', { d: 'M9 24c4-6 8-9 13-12', stroke: '#EEF6E2', 'stroke-width': 1.6, fill: 'none', 'stroke-linecap': 'round' }));
  }

  // ---------- Formatting ----------

  const num = (n) => (n === null || n === undefined ? '–' : NF.format(n));
  const pct = (n, digits = 0) => (n === null || n === undefined ? '–' : `${n.toFixed(digits).replace('.', ',')} %`);
  const ms = (n) => (n === null || n === undefined ? '–' : `${Math.round(n)} ms`);
  const dec = (n, digits = 2) => (n === null || n === undefined ? '–' : n.toFixed(digits).replace('.', ','));

  function bytes(n) {
    if (n === null || n === undefined) return '–';
    const units = ['o', 'Kio', 'Mio', 'Gio', 'Tio'];
    let value = n;
    let unit = 0;
    while (value >= 1024 && unit < units.length - 1) { value /= 1024; unit += 1; }
    return `${value.toFixed(unit === 0 ? 0 : 1).replace('.', ',')} ${units[unit]}`;
  }

  function date(iso) {
    if (!iso) return '–';
    const d = new Date(iso);
    return Number.isNaN(d.getTime()) ? iso : DATE.format(d);
  }

  function ago(iso) {
    if (!iso) return 'jamais';
    const seconds = (new Date(iso).getTime() - Date.now()) / 1000;
    const table = [['year', 31536000], ['month', 2592000], ['day', 86400], ['hour', 3600], ['minute', 60]];
    for (const [unit, size] of table) if (Math.abs(seconds) >= size) return RELATIVE.format(Math.round(seconds / size), unit);
    return "à l'instant";
  }

  function duration(seconds) {
    if (seconds === null || seconds === undefined) return '–';
    const d = Math.floor(seconds / 86400);
    const hh = Math.floor((seconds % 86400) / 3600);
    const mm = Math.floor((seconds % 3600) / 60);
    if (d > 0) return `${d} j ${hh} h`;
    if (hh > 0) return `${hh} h ${mm} min`;
    return `${mm} min`;
  }

  function premiumPill(user) {
    if (user.premium) {
      const label = user.premiumSource === 'google_play' ? 'Premium payé' : 'Premium offert';
      return h('span', { class: user.premiumSource === 'google_play' ? 'pill green' : 'pill teal' }, label);
    }
    if (user.premiumState) return h('span', { class: 'pill gray' }, 'Expiré');
    return h('span', { class: 'pill gray' }, 'Gratuit');
  }

  // ---------- Notifications ----------

  function toast(message, isError = false) {
    const el = h('div', { class: isError ? 'toast error' : 'toast' }, message);
    toasts.appendChild(el);
    setTimeout(() => el.remove(), isError ? 7000 : 4000);
  }

  // ---------- API ----------

  class ApiError extends Error {
    constructor(status, code, message) {
      super(message);
      this.status = status;
      this.code = code;
    }
  }

  async function api(path, options = {}) {
    const method = options.method || 'GET';
    const headers = { Accept: 'application/json' };
    if (options.body !== undefined) headers['Content-Type'] = 'application/json';
    if (method !== 'GET' && state.session) headers['X-CSRF-Token'] = state.session.csrfToken;
    let response;
    try {
      response = await fetch(`/api${path}`, {
        method,
        headers,
        credentials: 'same-origin',
        cache: 'no-store',
        redirect: 'error',
        body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
      });
    } catch (e) {
      throw new ApiError(0, 'network', 'Serveur injoignable. Vérifie ta connexion.');
    }
    if (response.status === 204) { touchIdle(); return null; }
    let data = null;
    try { data = await response.json(); } catch (e) { data = null; }
    if (!response.ok) {
      const code = (data && data.code) || 'error';
      const message = MESSAGES[code] || (data && data.message) || `Erreur ${response.status}`;
      if (response.status === 401 && path !== '/login') {
        signedOut('Session terminée, reconnecte-toi.');
      }
      throw new ApiError(response.status, code, message);
    }
    touchIdle();
    return data;
  }

  function touchIdle() {
    if (state.session) state.idleDeadline = Date.now() + state.session.idleMinutes * 60 * 1000;
  }

  // ---------- Session ----------

  async function boot() {
    try {
      state.session = await api('/session');
      touchIdle();
      startShell();
    } catch (e) {
      if (e.status !== 401) toast(e.message, true);
      renderLogin();
    }
  }

  function signedOut(message) {
    stopTimers();
    state.session = null;
    closeOverlays();
    renderLogin(message);
  }

  function stopTimers() {
    clearInterval(state.refreshTimer);
    clearInterval(state.clockTimer);
    state.refreshTimer = null;
    state.clockTimer = null;
  }

  function renderLogin(message) {
    stopTimers();
    const error = h('div', { class: message ? 'note' : 'hidden' }, message || '');
    const email = h('input', { type: 'email', name: 'email', autocomplete: 'username', required: true, maxlength: 200 });
    const password = h('input', { type: 'password', name: 'password', autocomplete: 'current-password', required: true, maxlength: 200 });
    const code = h('input', {
      type: 'text', name: 'code', class: 'code-input', inputmode: 'numeric', autocomplete: 'one-time-code',
      pattern: '[0-9 ]{6,7}', maxlength: 7, required: true, placeholder: '000000',
    });
    const submit = h('button', { class: 'btn block', type: 'submit' }, 'Se connecter');

    const form = h('form', {
      class: 'login-card',
      novalidate: true,
      onsubmit: async (event) => {
        event.preventDefault();
        if (!email.value || !password.value || code.value.replace(/\D/g, '').length !== 6) {
          error.className = 'error-box';
          error.textContent = 'Remplis l’e-mail, le mot de passe et le code à 6 chiffres.';
          return;
        }
        submit.disabled = true;
        submit.textContent = 'Vérification…';
        try {
          state.session = await api('/login', {
            method: 'POST',
            body: { email: email.value.trim(), password: password.value, code: code.value.replace(/\D/g, '') },
          });
          password.value = '';
          touchIdle();
          startShell();
        } catch (e) {
          error.className = 'error-box';
          error.textContent = e.message;
          code.value = '';
          submit.disabled = false;
          submit.textContent = 'Se connecter';
          code.focus();
        }
      },
    },
    h('div', { class: 'brand' }, h('div', { class: 'brand-logo' }, leaf()),
      h('div', null, h('div', { class: 'brand-name' }, 'Bloomit'), h('div', { class: 'brand-sub' }, 'Administration'))),
    error,
    h('label', null, 'E-mail', email),
    h('label', null, 'Mot de passe', password),
    h('label', null, 'Code de l’application d’authentification', code),
    submit,
    h('p', { class: 'muted small' }, 'Accès réservé. Chaque connexion est enregistrée. Après 5 échecs, le compte est bloqué 15 minutes.'));

    app.replaceChildren(h('div', { class: 'login' }, form));
    email.focus();
  }

  // ---------- Shell ----------

  const ROUTES = [
    ['dashboard', 'Tableau de bord'],
    ['users', 'Utilisateurs'],
    ['server', 'Serveur'],
    ['services', 'Services'],
    ['audit', 'Journal'],
  ];

  let mainEl = null;
  let clockEl = null;

  function startShell() {
    const nav = h('nav', { class: 'nav', 'aria-label': 'Navigation' },
      ROUTES.map(([id, label]) => h('a', { href: `#/${id}`, dataset: { route: id } }, icon(ICONS[id]), h('span', null, label))));
    clockEl = h('span', null, '');
    const logout = h('button', {
      class: 'btn ghost small',
      type: 'button',
      onclick: async () => {
        try { await api('/logout', { method: 'POST', body: {} }); } catch (e) { /* the session ends anyway */ }
        signedOut('Tu es déconnecté.');
      },
    }, 'Se déconnecter');

    mainEl = h('main', { class: 'main' });
    app.replaceChildren(h('div', { class: 'shell' },
      h('aside', { class: 'sidebar' },
        h('div', { class: 'brand' }, h('div', { class: 'brand-logo' }, leaf()),
          h('div', null, h('div', { class: 'brand-name' }, 'Bloomit'), h('div', { class: 'brand-sub' }, 'Administration'))),
        nav,
        h('div', { class: 'sidebar-foot' }, h('div', { class: 'who' }, state.session.email), clockEl, logout)),
      mainEl));

    clearInterval(state.clockTimer);
    state.clockTimer = setInterval(updateClock, 1000);
    updateClock();
    window.onhashchange = route;
    route();
  }

  function updateClock() {
    if (!state.session || !clockEl) return;
    const left = Math.max(0, Math.round((state.idleDeadline - Date.now()) / 1000));
    if (left === 0) { signedOut('Session fermée après inactivité.'); return; }
    clockEl.textContent = `Session : ${Math.floor(left / 60)} min ${String(left % 60).padStart(2, '0')} s`;
  }

  function route() {
    if (!state.session) return;
    const id = (location.hash.replace(/^#\//, '') || 'dashboard').split('?')[0];
    state.route = ROUTES.some(([r]) => r === id) ? id : 'dashboard';
    document.querySelectorAll('.nav a').forEach((a) => a.classList.toggle('active', a.dataset.route === state.route));
    clearInterval(state.refreshTimer);
    state.refreshTimer = null;
    closeOverlays();
    const views = { dashboard: viewDashboard, users: viewUsers, server: viewServer, services: viewServices, audit: viewAudit };
    views[state.route]();
  }

  function page(title, subtitle, ...content) {
    const updated = h('span', { class: 'updated' }, '');
    mainEl.replaceChildren(
      h('div', { class: 'page-head' }, h('div', null, h('h1', null, title), subtitle ? h('p', { class: 'muted' }, subtitle) : null), updated),
      ...content);
    return updated;
  }

  // Loads data now and again every intervalSeconds while the page stays open
  function live(load, intervalSeconds, updatedEl) {
    const routeAtStart = state.route;
    const run = async () => {
      if (state.route !== routeAtStart || !state.session) return;
      try {
        await load();
        if (updatedEl) updatedEl.textContent = `Mis à jour ${new Date().toLocaleTimeString('fr-FR')}`;
      } catch (e) {
        if (e.status !== 401) toast(e.message, true);
      }
    };
    run();
    if (intervalSeconds) state.refreshTimer = setInterval(run, intervalSeconds * 1000);
  }

  function loading() {
    return h('div', { class: 'empty' }, h('span', { class: 'spinner' }));
  }

  function kpi(label, value, sub) {
    return h('div', { class: 'card kpi' }, h('div', { class: 'label' }, label), h('div', { class: 'value' }, value), sub ? h('div', { class: 'sub' }, sub) : null);
  }

  function meter(fraction, warnAt = 0.75, badAt = 0.9) {
    const value = Math.max(0, Math.min(1, fraction || 0));
    const bar = h('span');
    bar.style.width = `${(value * 100).toFixed(1)}%`;
    const level = value >= badAt ? ' bad' : value >= warnAt ? ' warn' : '';
    return h('div', { class: `meter${level}` }, bar);
  }

  function statRow(label, valueText, fraction, warnAt, badAt) {
    return h('div', { class: 'stat-row' }, h('div', { class: 'top' }, h('span', null, label), h('b', null, valueText)),
      fraction === null || fraction === undefined ? null : meter(fraction, warnAt, badAt));
  }

  function facts(pairs) {
    return h('dl', { class: 'facts' }, pairs.filter(Boolean).map(([k, v]) => [h('dt', null, k), h('dd', null, v)]));
  }

  // ---------- Charts (SVG drawn here, no library) ----------

  function barChart(series, labels, options = {}) {
    const width = 600;
    const height = 160;
    const pad = { left: 30, right: 6, top: 8, bottom: 20 };
    const count = labels.length;
    const max = Math.max(1, ...series.flatMap((one) => one.values));
    const innerW = width - pad.left - pad.right;
    const innerH = height - pad.top - pad.bottom;
    const slot = innerW / Math.max(1, count);
    const barW = Math.max(2, (slot * 0.78) / series.length);
    const svg = s('svg', { class: 'chart', viewBox: `0 0 ${width} ${height}`, preserveAspectRatio: 'none', role: 'img', 'aria-label': options.label || 'Graphique' });
    svg.appendChild(s('line', { class: 'axis', x1: pad.left, x2: width - pad.right, y1: height - pad.bottom, y2: height - pad.bottom }));
    svg.appendChild(s('text', { x: 2, y: pad.top + 8 }, String(max)));
    svg.appendChild(s('text', { x: 2, y: height - pad.bottom }, '0'));
    series.forEach((one, si) => {
      one.values.forEach((value, i) => {
        const barH = (value / max) * innerH;
        const x = pad.left + i * slot + (slot - barW * series.length) / 2 + si * barW;
        const rect = s('rect', { class: `bar ${one.className || ''}`, x, y: height - pad.bottom - barH, width: barW, height: Math.max(0, barH), rx: 1.5 });
        rect.appendChild(s('title', {}, `${labels[i]} · ${one.name} : ${value}`));
        svg.appendChild(rect);
      });
    });
    const every = Math.max(1, Math.ceil(count / 8));
    labels.forEach((label, i) => {
      if (i % every !== 0 && i !== count - 1) return;
      svg.appendChild(s('text', { x: pad.left + i * slot + slot / 2, y: height - 5, 'text-anchor': 'middle' }, label));
    });
    return svg;
  }

  function lineChart(series, options = {}) {
    const width = 600;
    const height = 160;
    const pad = { left: 30, right: 6, top: 8, bottom: 14 };
    const count = Math.max(...series.map((one) => one.values.length), 2);
    const max = options.max || Math.max(1, ...series.flatMap((one) => one.values.filter((v) => v !== null)));
    const innerW = width - pad.left - pad.right;
    const innerH = height - pad.top - pad.bottom;
    const svg = s('svg', { class: 'chart', viewBox: `0 0 ${width} ${height}`, preserveAspectRatio: 'none', role: 'img', 'aria-label': options.label || 'Graphique' });
    svg.appendChild(s('line', { class: 'axis', x1: pad.left, x2: width - pad.right, y1: height - pad.bottom, y2: height - pad.bottom }));
    svg.appendChild(s('text', { x: 2, y: pad.top + 8 }, options.maxLabel || String(Math.round(max))));
    series.forEach((one) => {
      const points = one.values.map((value, i) => (value === null ? null
        : [pad.left + (i / (count - 1)) * innerW, height - pad.bottom - (Math.min(value, max) / max) * innerH]));
      const valid = points.filter(Boolean);
      if (valid.length < 2) return;
      const d = valid.map((p, i) => `${i === 0 ? 'M' : 'L'}${p[0].toFixed(1)},${p[1].toFixed(1)}`).join(' ');
      if (one.area) {
        svg.appendChild(s('path', { class: 'area', d: `${d} L${valid[valid.length - 1][0].toFixed(1)},${height - pad.bottom} L${valid[0][0].toFixed(1)},${height - pad.bottom} Z` }));
      }
      svg.appendChild(s('path', { class: `line ${one.className || ''}`, d }));
    });
    return svg;
  }

  function legend(items) {
    return h('div', { class: 'legend' }, items.map(([cls, label]) => h('span', null, h('i', { class: cls }), label)));
  }

  // ---------- Dashboard ----------

  function viewDashboard() {
    const body = h('div', { class: 'grid' }, loading());
    const updated = page('Tableau de bord', 'Comptes, Premium et trafic de l’API', body);
    live(async () => {
      const data = await api('/overview');
      const b = data.business;
      const t = data.traffic;
      const errorRate = t.lastHourRequests ? (t.lastHourServerErrors / t.lastHourRequests) * 100 : 0;
      const daily = data.daily;
      const minutes = t.minutes;

      body.replaceChildren(
        h('div', { class: 'grid kpis' },
          kpi('Comptes', num(b.usersTotal), `+${num(b.usersToday)} aujourd’hui · +${num(b.users7d)} sur 7 j`),
          kpi('Premium actifs', num(b.premiumActive), `${num(b.premiumPaid)} payés · ${num(b.premiumOffered)} offerts`),
          kpi('Actifs', num(b.active24h), `24 h · ${num(b.active7d)} sur 7 j · ${num(b.active30d)} sur 30 j`),
          kpi('Sessions ouvertes', num(b.openSessions), `${num(b.googleAccounts)} comptes Google`),
          kpi('Arbres Duo', num(b.duos), `${num(b.validatedDays7d)} journées réussies sur 7 j`),
          kpi('Requêtes (1 h)', num(t.lastHourRequests), `p95 ${ms(t.p95Ms)} · erreurs ${pct(errorRate, 1)}`)),
        h('div', { class: 'grid two' },
          h('div', { class: 'card' },
            h('div', { class: 'card-head' }, h('h2', null, 'Inscriptions et activité · 30 jours'),
              h('span', { class: 'muted small' }, `${num(daily.reduce((a, d) => a + d.signups, 0))} inscriptions`)),
            barChart([
              { name: 'Inscriptions', values: daily.map((d) => d.signups), className: '' },
              { name: 'Comptes actifs', values: daily.map((d) => d.active), className: 'alt' },
            ], daily.map((d) => DAY.format(new Date(`${d.day}T12:00:00`))), { label: 'Inscriptions et comptes actifs par jour' }),
            legend([['green', 'Inscriptions'], ['light', 'Comptes actifs (connexion ou synchro)']])),
          h('div', { class: 'card' },
            h('div', { class: 'card-head' }, h('h2', null, 'Trafic de l’API · 60 minutes'),
              h('span', { class: 'muted small' }, `p50 ${ms(t.p50Ms)} · p95 ${ms(t.p95Ms)} · max ${ms(t.maxMs)}`)),
            lineChart([
              { values: minutes.map((m) => m.requests), area: true },
              { values: minutes.map((m) => m.clientErrors), className: 'teal' },
              { values: minutes.map((m) => m.serverErrors), className: 'red' },
            ], { label: 'Requêtes par minute' }),
            legend([['green', 'Requêtes/min'], ['teal', 'Erreurs 4xx'], ['red', 'Erreurs 5xx']]))),
        h('div', { class: 'grid two' },
          h('div', { class: 'card' }, h('h2', null, 'Routes les plus appelées (1 h)'),
            t.topRoutes.length === 0 ? h('div', { class: 'empty' }, 'Aucune requête depuis une heure.')
              : h('div', { class: 'table-wrap' }, h('table', null,
                h('thead', null, h('tr', null, h('th', null, 'Route'), h('th', { class: 'num' }, 'Requêtes'), h('th', { class: 'num' }, 'Moy.'), h('th', { class: 'num' }, '5xx'))),
                h('tbody', null, t.topRoutes.map((r) => h('tr', null,
                  h('td', { class: 'mono' }, r.route), h('td', { class: 'num' }, num(r.requests)), h('td', { class: 'num' }, ms(r.avgMs)),
                  h('td', { class: 'num' }, r.serverErrors ? h('span', { class: 'pill red' }, num(r.serverErrors)) : '0'))))))),
          h('div', { class: 'card' }, h('h2', null, 'Dernières erreurs serveur (5xx)'),
            t.recentErrors.length === 0 ? h('div', { class: 'empty' }, 'Aucune erreur 5xx depuis le démarrage. 🎉')
              : h('div', { class: 'table-wrap' }, h('table', null,
                h('thead', null, h('tr', null, h('th', null, 'Quand'), h('th', null, 'Requête'), h('th', null, 'Code'), h('th', null, 'Request-Id'))),
                h('tbody', null, t.recentErrors.map((e) => h('tr', null,
                  h('td', null, ago(e.at)), h('td', { class: 'mono' }, `${e.method} ${e.route}`),
                  h('td', null, h('span', { class: 'pill red' }, String(e.status))), h('td', { class: 'mono' }, e.requestId || '–')))))),
            h('p', { class: 'muted small' }, 'Le Request-Id permet de retrouver l’erreur dans les logs : sudo bloomit-logs api'))),
        h('div', { class: 'grid two' },
          h('div', { class: 'card' }, h('h2', null, 'Habitudes Premium activées'),
            h('div', { class: 'stat-list' }, ['nutrition', 'sleep', 'fasting', 'breathing'].map((key) => {
              const count = b.premiumHabits[key] || 0;
              return statRow(HABITS[key], num(count), b.premiumActive ? count / Math.max(b.premiumActive, count) : 0, 2, 2);
            }))),
          h('div', { class: 'card' }, h('h2', null, 'Données'),
            facts([
              ['Journées reçues aujourd’hui', num(b.daysToday)],
              ['Journées synchronisées (7 j)', num(b.syncedDays7d)],
              ['Taille de la base', bytes(b.databaseBytes)],
              ['Requêtes depuis le démarrage', num(t.totalRequests)],
              ['Erreurs 5xx depuis le démarrage', num(t.totalServerErrors)],
              ['Refus 401 / 429 (1 h)', `${num(t.lastHourUnauthorized)} / ${num(t.lastHourRateLimited)}`],
              ['API démarrée', date(t.startedAt)],
            ]))));
    }, 30, updated);
  }

  // ---------- Users ----------

  function viewUsers() {
    const search = h('input', { type: 'search', placeholder: 'E-mail, nom ou n° de compte', value: state.users.q, 'aria-label': 'Rechercher' });
    const filter = h('select', { 'aria-label': 'Filtre' },
      [['all', 'Tous les comptes'], ['premium', 'Premium actifs'], ['offered', 'Premium offerts'], ['free', 'Gratuits'], ['google', 'Comptes Google']]
        .map(([value, label]) => h('option', { value, selected: state.users.filter === value }, label)));
    const duration = h('select', { 'aria-label': 'Durée du Premium offert' },
      DURATIONS.map(([value, label]) => h('option', { value, selected: state.grantDuration === value }, label)));
    duration.addEventListener('change', () => { state.grantDuration = duration.value; });

    const tableBox = h('div', { class: 'card' }, loading());
    const updated = page('Utilisateurs', 'Rechercher un compte, offrir ou retirer Premium, fermer ses sessions',
      h('div', { class: 'toolbar' }, search, filter,
        h('span', { class: 'muted small' }, 'Durée du bouton « Passer Premium » :'), duration),
      tableBox);

    let debounce = null;
    search.addEventListener('input', () => {
      clearTimeout(debounce);
      debounce = setTimeout(() => { state.users.q = search.value; state.users.page = 1; load(); }, 300);
    });
    filter.addEventListener('change', () => { state.users.filter = filter.value; state.users.page = 1; load(); });

    async function load() {
      const params = new URLSearchParams({ q: state.users.q, filter: state.users.filter, page: String(state.users.page) });
      const data = await api(`/users?${params}`);
      updated.textContent = `${num(data.total)} compte(s)`;
      if (data.users.length === 0) {
        tableBox.replaceChildren(h('div', { class: 'empty' }, 'Aucun compte ne correspond.'));
        return;
      }
      const pages = Math.max(1, Math.ceil(data.total / data.pageSize));
      tableBox.replaceChildren(
        h('div', { class: 'table-wrap' }, h('table', null,
          h('thead', null, h('tr', null, h('th', null, 'Compte'), h('th', null, 'Connexion'), h('th', null, 'Statut'),
            h('th', null, 'Inscrit'), h('th', null, 'Dernière activité'), h('th', { class: 'num' }, 'Actions'))),
          h('tbody', null, data.users.map((user) => userRow(user, load))))),
        h('div', { class: 'pager' },
          h('button', { class: 'btn ghost small', type: 'button', disabled: data.page <= 1, onclick: () => { state.users.page -= 1; load(); } }, '← Précédent'),
          h('span', null, `Page ${data.page} / ${pages}`),
          h('button', { class: 'btn ghost small', type: 'button', disabled: data.page >= pages, onclick: () => { state.users.page += 1; load(); } }, 'Suivant →')));
    }

    live(load, 0, null);
  }

  function userRow(user, reload) {
    const actions = h('td', { class: 'actions' });
    if (user.premium && user.premiumSource !== 'google_play') {
      actions.appendChild(h('button', {
        class: 'btn ghost small', type: 'button',
        onclick: (event) => { event.stopPropagation(); removePremium(user, reload); },
      }, 'Retirer Premium'));
    } else if (!user.premium) {
      actions.appendChild(h('button', {
        class: 'btn small', type: 'button',
        onclick: (event) => { event.stopPropagation(); grantPremium(user, state.grantDuration, reload, event.currentTarget); },
      }, 'Passer Premium'));
    } else {
      actions.appendChild(h('span', { class: 'muted small' }, 'Payé via Google Play'));
    }
    return h('tr', { class: 'clickable', onclick: () => openUser(user.id, reload) },
      h('td', null, h('div', { class: 'user-cell' }, h('b', null, user.displayName), h('span', { class: 'muted small' }, `#${user.id} · ${user.email || 'sans e-mail'}`))),
      h('td', null, user.providers.map((p) => h('span', { class: 'pill gray' }, PROVIDERS[p] || p)), user.inDuo ? h('span', { class: 'pill amber' }, 'Duo') : null),
      h('td', null, premiumPill(user), user.premium && user.premiumUntil ? h('div', { class: 'muted small' }, `jusqu’au ${date(user.premiumUntil)}`) : null),
      h('td', null, date(user.createdAt)),
      h('td', null, ago(user.lastActiveAt)),
      actions);
  }

  async function grantPremium(user, durationKey, reload, button) {
    if (button) { button.disabled = true; button.textContent = '…'; }
    try {
      const result = await api(`/users/${user.id}/premium`, { method: 'POST', body: { duration: durationKey } });
      const label = (DURATIONS.find(([k]) => k === durationKey) || [, durationKey])[1];
      toast(`${user.displayName} est Premium (${label}, jusqu’au ${date(result.premiumUntil)}).`);
      reload();
    } catch (e) {
      toast(e.message, true);
      if (button) { button.disabled = false; button.textContent = 'Passer Premium'; }
    }
  }

  function removePremium(user, reload) {
    confirmDialog({
      title: 'Retirer Premium ?',
      text: `${user.displayName} (#${user.id}) repasse en gratuit tout de suite. Ses journées restent sur le serveur mais ne se synchronisent plus.`,
      confirm: 'Retirer Premium',
      danger: true,
      onConfirm: async () => {
        await api(`/users/${user.id}/premium/remove`, { method: 'POST', body: {} });
        toast(`Premium retiré pour ${user.displayName}.`);
        reload();
      },
    });
  }

  async function openUser(id, reloadList) {
    closeOverlays();
    const drawer = h('div', { class: 'drawer', role: 'dialog', 'aria-modal': 'true', 'aria-label': 'Fiche du compte' }, loading());
    const overlay = h('div', { class: 'overlay', onclick: (event) => { if (event.target === overlay) overlay.remove(); } }, drawer);
    document.body.appendChild(overlay);

    const refresh = async () => {
      try {
        const d = await api(`/users/${id}`);
        renderUserDrawer(drawer, overlay, d, async () => { await refresh(); reloadList(); });
      } catch (e) {
        drawer.replaceChildren(h('div', { class: 'error-box' }, e.message));
      }
    };
    refresh();
  }

  function renderUserDrawer(drawer, overlay, d, refresh) {
    const u = d.user;
    const sub = d.subscription;
    const premiumActions = h('div', { class: 'action-row' });
    if (!u.premium) {
      const duration = h('select', { 'aria-label': 'Durée' }, DURATIONS.map(([value, label]) => h('option', { value, selected: state.grantDuration === value }, label)));
      premiumActions.append(duration, h('button', {
        class: 'btn', type: 'button',
        onclick: (event) => grantPremium(u, duration.value, refresh, event.currentTarget),
      }, 'Passer Premium'));
    } else if (u.premiumSource !== 'google_play') {
      premiumActions.append(h('button', { class: 'btn ghost', type: 'button', onclick: () => removePremium(u, refresh) }, 'Retirer Premium'));
    } else {
      premiumActions.append(h('span', { class: 'muted small' }, 'Abonnement payé : remboursement ou annulation depuis la Google Play Console.'));
    }

    const profileLabels = { walkerType: 'Type de marcheur', walkFrequency: 'Fréquence', mainGoal: 'Objectif', fitnessLevel: 'Forme' };

    drawer.replaceChildren(
      h('div', { class: 'drawer-head' },
        h('div', null, h('h1', null, u.displayName), h('p', { class: 'muted' }, `Compte #${u.id} · ${u.email || 'sans e-mail'}`)),
        h('button', { class: 'btn ghost small', type: 'button', onclick: () => overlay.remove() }, 'Fermer')),
      h('div', { class: 'card' },
        h('div', { class: 'card-head' }, h('h2', null, 'Premium'), premiumPill(u)),
        sub ? facts([
          ['Source', SOURCES[sub.platform] || sub.platform],
          ['État', sub.state],
          ['Fin', date(sub.expiresAt)],
          ['Renouvellement auto', sub.autoRenewing ? 'oui' : 'non'],
          ['Vérifié le', date(sub.checkedAt)],
        ]) : h('p', { class: 'muted' }, 'Jamais abonné.'),
        premiumActions),
      h('div', { class: 'card' }, h('h2', null, 'Compte'),
        facts([
          ['Connexion', u.providers.map((p) => PROVIDERS[p] || p).join(', ') || '–'],
          ['Inscrit le', date(u.createdAt)],
          ['Dernière activité', `${ago(u.lastActiveAt)} (${date(u.lastActiveAt)})`],
          ['Fuseau', d.timezone],
          ['Questionnaire', d.onboardingDone ? 'terminé' : 'pas terminé'],
          ['Arbre', `${TREES[d.species] || d.species} · ${TREES[d.decor] || d.decor}`],
          ['Arbre Duo', d.partner ? `avec ${d.partner.displayName} (#${d.partner.id})` : 'non'],
          ...Object.entries(d.profile).map(([key, value]) => [profileLabels[key] || key, ANSWERS[value] || value || '–']),
        ])),
      h('div', { class: 'card' }, h('h2', null, 'Habitudes et journées'),
        facts([
          ['Journées synchronisées', num(d.dayStats.days)],
          ['Journées réussies', num(d.dayStats.validated)],
          ['Première / dernière', `${d.dayStats.firstDay || '–'} → ${d.dayStats.lastDay || '–'}`],
          ['Dernier envoi', date(d.dayStats.lastUpdate)],
        ]),
        d.habits.length ? h('div', { class: 'action-row' }, d.habits.map((habit) =>
          h('span', { class: habit.active ? 'pill green' : 'pill gray' }, `${HABITS[habit.habit] || habit.habit} · ${String(habit.goal).replace('.', ',')}`)))
          : h('p', { class: 'muted small' }, 'Réglages par défaut (marche et eau).')),
      h('div', { class: 'card' },
        h('div', { class: 'card-head' }, h('h2', null, `Sessions (${num(d.openSessions)} ouvertes)`),
          h('button', {
            class: 'btn ghost small', type: 'button', disabled: d.openSessions === 0,
            onclick: () => confirmDialog({
              title: 'Fermer toutes les sessions ?',
              text: `${u.displayName} sera déconnecté de tous ses appareils tout de suite.`,
              confirm: 'Fermer les sessions',
              onConfirm: async () => {
                await api(`/users/${u.id}/sessions/revoke`, { method: 'POST', body: {} });
                toast('Sessions fermées.');
                refresh();
              },
            }),
          }, 'Déconnecter partout')),
        d.sessions.length === 0 ? h('p', { class: 'muted' }, 'Aucune session.') : h('div', { class: 'table-wrap' }, h('table', null,
          h('thead', null, h('tr', null, h('th', null, 'Appareil'), h('th', null, 'Ouverte'), h('th', null, 'État'))),
          h('tbody', null, d.sessions.map((session) => h('tr', null,
            h('td', null, session.device || '–'),
            h('td', null, date(session.createdAt)),
            h('td', null, session.revokedAt ? h('span', { class: 'pill gray' }, 'fermée')
              : new Date(session.expiresAt) < new Date() ? h('span', { class: 'pill gray' }, 'expirée') : h('span', { class: 'pill green' }, 'ouverte')))))))),
      h('div', { class: 'card' }, h('h2', null, 'Historique admin'),
        d.audit.length === 0 ? h('p', { class: 'muted' }, 'Aucune action sur ce compte.') : auditTable(d.audit, false)),
      h('div', { class: 'card' }, h('h2', null, 'Zone dangereuse'),
        h('p', { class: 'muted small' }, 'Supprime le compte, ses journées, ses réglages et son Arbre Duo. Un abonnement Google Play n’est pas arrêté pour autant.'),
        h('button', { class: 'btn danger', type: 'button', onclick: () => deleteUser(u, overlay, refresh) }, 'Supprimer ce compte')));
  }

  function deleteUser(user, overlay) {
    const confirmInput = h('input', { type: 'text', inputmode: 'numeric', autocomplete: 'off', placeholder: String(user.id) });
    const codeInput = h('input', { type: 'text', class: 'code-input', inputmode: 'numeric', autocomplete: 'one-time-code', maxlength: 7, placeholder: '000000' });
    confirmDialog({
      title: `Supprimer le compte #${user.id} ?`,
      text: `${user.displayName} · ${user.email || 'sans e-mail'}. Cette action est définitive.`,
      fields: [h('label', null, `Tape le numéro du compte (${user.id})`, confirmInput), h('label', null, 'Nouveau code de ton application d’authentification', codeInput)],
      confirm: 'Supprimer définitivement',
      danger: true,
      onConfirm: async () => {
        await api(`/users/${user.id}/delete`, { method: 'POST', body: { confirm: confirmInput.value, code: codeInput.value.replace(/\D/g, '') } });
        toast(`Compte #${user.id} supprimé.`);
        overlay.remove();
        if (state.route === 'users') viewUsers();
      },
    });
  }

  function confirmDialog({ title, text, fields = [], confirm, danger = false, onConfirm }) {
    const error = h('div', { class: 'hidden' });
    const ok = h('button', { class: danger ? 'btn danger' : 'btn', type: 'submit' }, confirm);
    const dialog = h('form', {
      class: 'dialog', role: 'alertdialog', 'aria-modal': 'true',
      onsubmit: async (event) => {
        event.preventDefault();
        ok.disabled = true;
        try {
          await onConfirm();
          overlay.remove();
        } catch (e) {
          error.className = 'error-box';
          error.textContent = e.message;
          ok.disabled = false;
        }
      },
    },
    h('h2', null, title), h('p', { class: 'muted' }, text), ...fields, error,
    h('div', { class: 'buttons' }, h('button', { class: 'btn ghost', type: 'button', onclick: () => overlay.remove() }, 'Annuler'), ok));
    const overlay = h('div', { class: 'overlay center', onclick: (event) => { if (event.target === overlay) overlay.remove(); } }, dialog);
    document.body.appendChild(overlay);
    (dialog.querySelector('input') || ok).focus();
  }

  function closeOverlays() {
    document.querySelectorAll('.overlay').forEach((el) => el.remove());
  }

  // ---------- Server ----------

  function viewServer() {
    const body = h('div', { class: 'grid' }, loading());
    const updated = page('Serveur', 'Charge du VPS (Escapin compris) et du processus de l’API', body);
    live(async () => {
      const m = await api('/server');
      const memUsed = m.memoryTotalBytes && m.memoryAvailableBytes !== null ? m.memoryTotalBytes - m.memoryAvailableBytes : null;
      const diskUsed = m.diskTotalBytes - m.diskFreeBytes;
      const cores = m.hostCores || m.containerCores;
      const history = m.history;
      body.replaceChildren(
        h('div', { class: 'grid kpis' },
          kpi('CPU du serveur', pct(m.hostCpuPercent), `${cores} cœur(s)`),
          kpi('Charge (load 1 min)', dec(m.load1), `5 min ${dec(m.load5)} · 15 min ${dec(m.load15)}`),
          kpi('Mémoire du serveur', memUsed === null ? '–' : bytes(memUsed), `sur ${bytes(m.memoryTotalBytes)}`),
          kpi('Disque', bytes(diskUsed), `sur ${bytes(m.diskTotalBytes)} · ${bytes(m.diskFreeBytes)} libres`),
          kpi('Serveur allumé depuis', duration(m.hostUptimeSeconds), ''),
          kpi('API démarrée depuis', duration(m.jvmUptimeSeconds), `Java ${m.javaVersion}`)),
        h('div', { class: 'grid two' },
          h('div', { class: 'card' }, h('h2', null, 'Utilisation'),
            h('div', { class: 'stat-list' },
              statRow('CPU du serveur', pct(m.hostCpuPercent), (m.hostCpuPercent || 0) / 100),
              statRow('Charge / cœurs', m.load1 === null ? '–' : `${dec(m.load1)} / ${cores}`, m.load1 === null ? 0 : m.load1 / cores, 0.7, 1),
              statRow('Mémoire du serveur', memUsed === null ? '–' : `${bytes(memUsed)} / ${bytes(m.memoryTotalBytes)}`, memUsed === null ? 0 : memUsed / m.memoryTotalBytes, 0.8, 0.92),
              m.swapTotalBytes ? statRow('Swap', `${bytes(m.swapTotalBytes - m.swapFreeBytes)} / ${bytes(m.swapTotalBytes)}`, (m.swapTotalBytes - m.swapFreeBytes) / m.swapTotalBytes, 0.3, 0.6) : null,
              statRow('Disque', `${bytes(diskUsed)} / ${bytes(m.diskTotalBytes)}`, diskUsed / m.diskTotalBytes, 0.8, 0.9),
              m.containerMemoryLimitBytes ? statRow('Mémoire du conteneur API', `${bytes(m.containerMemoryBytes)} / ${bytes(m.containerMemoryLimitBytes)}`, m.containerMemoryBytes / m.containerMemoryLimitBytes, 0.85, 0.95) : null,
              statRow('Tas Java (heap)', `${bytes(m.heapUsedBytes)} / ${bytes(m.heapMaxBytes)}`, m.heapUsedBytes / m.heapMaxBytes, 0.8, 0.92))),
          h('div', { class: 'card' },
            h('div', { class: 'card-head' }, h('h2', null, 'Dernière heure'), h('span', { class: 'muted small' }, 'un point toutes les 15 s')),
            history.length < 2 ? h('div', { class: 'empty' }, 'Les mesures arrivent, la courbe s’affiche dans une minute.')
              : lineChart([
                { values: history.map((p) => p.cpuPercent), area: true },
                { values: history.map((p) => p.memoryPercent), className: 'teal' },
              ], { max: 100, maxLabel: '100 %', label: 'CPU et mémoire du serveur' }),
            legend([['green', 'CPU %'], ['teal', 'Mémoire %']]))),
        h('div', { class: 'card' }, h('h2', null, 'Processus de l’API (JVM)'),
          facts([
            ['CPU du processus', pct(m.processCpuPercent)],
            ['Cœurs visibles', String(m.containerCores)],
            ['Hors tas (non-heap)', bytes(m.nonHeapUsedBytes)],
            ['Threads', num(m.threads)],
            ['Ramasse-miettes', `${num(m.gcCount)} passages · ${num(m.gcTimeMs)} ms au total`],
          ])));
    }, 15, updated);
  }

  // ---------- Services ----------

  function viewServices() {
    const body = h('div', { class: 'services' }, loading());
    const updated = page('Services', 'Base de données, cache, accès publics HTTPS et configuration Google', body);
    const LABELS = { up: ['green', 'OK'], degraded: ['amber', 'Attention'], down: ['red', 'En panne'], off: ['gray', 'Non configuré'] };
    live(async () => {
      const list = await api('/services');
      body.replaceChildren(...list.map((service) => {
        const [cls, label] = LABELS[service.status] || ['gray', service.status];
        return h('div', { class: 'card service' },
          h('div', { class: 'head' },
            h('div', { class: 'name' }, h('span', { class: `dot ${service.status}` }), service.name),
            h('span', { class: `pill ${cls}` }, label)),
          service.message ? h('div', { class: 'muted small' }, service.message) : null,
          facts([
            service.latencyMs !== null && service.latencyMs !== undefined ? ['Temps de réponse', `${service.latencyMs} ms`] : null,
            ...service.details.map((d) => [d.label, /^\d{4}-\d{2}-\d{2}T/.test(d.value) ? date(d.value) : d.value]),
          ]));
      }));
    }, 60, updated);
  }

  // ---------- Audit ----------

  function auditTable(rows, withTarget = true) {
    return h('div', { class: 'table-wrap' }, h('table', null,
      h('thead', null, h('tr', null, h('th', null, 'Date'), h('th', null, 'Admin'), h('th', null, 'Action'),
        withTarget ? h('th', null, 'Compte') : null, h('th', null, 'Détails'), h('th', null, 'IP'))),
      h('tbody', null, rows.map((row) => h('tr', null,
        h('td', null, date(row.createdAt)),
        h('td', null, row.adminEmail || '–'),
        h('td', null, h('span', { class: row.action.includes('failed') || row.action.includes('refused') || row.action.includes('deleted') ? 'pill red' : 'pill gray' }, ACTIONS[row.action] || row.action)),
        withTarget ? h('td', null, row.targetUserId ? h('a', { href: '#/users', onclick: (event) => { event.preventDefault(); openUser(row.targetUserId, () => {}); } }, `#${row.targetUserId}`) : '–') : null,
        h('td', { class: 'small' }, row.details || ''),
        h('td', { class: 'mono' }, row.ip || '–'))))));
  }

  function viewAudit() {
    const body = h('div', { class: 'card' }, loading());
    const updated = page('Journal', 'Les 200 dernières connexions et actions des admins', body);
    live(async () => {
      const rows = await api('/audit');
      body.replaceChildren(rows.length === 0 ? h('div', { class: 'empty' }, 'Journal vide.') : auditTable(rows));
    }, 0, updated);
  }

  boot();
})();
