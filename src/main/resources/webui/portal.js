// PPSSI-CDA role portals. Each page acts as one party of the network: the consortium, a domain
// authority, an organisation, a holder's wallet or a verifier. The page never decides an outcome:
// every action is a call to /api/portal/{action}, which runs the protocol and writes to the
// registries, and every verdict comes back from the verifier's checks on the ledger state.
"use strict";

(() => {
  const $ = (s, el = document) => el.querySelector(s);
  const $$ = (s, el = document) => [...el.querySelectorAll(s)];
  const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const short = (s, n = 10) => (s && s.length > n + 6 ? s.slice(0, n) + "…" + s.slice(-4) : s || "");
  const time = (iso) => (iso ? new Date(iso).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", second: "2-digit" }) : "");
  const cap = (s) => (s ? s[0].toUpperCase() + s.slice(1) : "");

  let S = null; // last state from the server
  const sel = { da: "", org: "", w: "", v: "", ...remembered() }; // who the person acts as, kept when the page is opened again
  const drafts = {}; // claims typed into issue forms, kept across re-renders

  function remembered() {
    try {
      return JSON.parse(localStorage.getItem("ppssi-acting-as")) || {};
    } catch {
      return {};
    }
  }

  // ---------------------------------------------------------------- server

  async function api(action, body) {
    const started = performance.now();
    const before = S ? S.txCount : 0;
    const r = await send(action, body);
    if (action !== "state") {
      document.dispatchEvent(new CustomEvent("ppssi:action", { detail: { action, body: body || {}, ok: r.ok, error: r.error,
        ms: Math.round(performance.now() - started), transactions: (r.transactions || []).filter((t) => t.n > before) } }));
    }
    return r;
  }

  async function send(action, body) {
    try {
      const res = await fetch(`/api/portal/${action}`, { method: "POST", headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body || {}) });
      return await res.json();
    } catch (e) {
      return { ok: false, error: "Server not reachable: " + e.message };
    }
  }

  async function act(action, body, okText) {
    const r = await api(action, body);
    if (!r.ok) {
      toast(r.error || "Failed", true);
      return r;
    }
    if (r.domains) {
      window.ppssiState = S = r;
      render();
    }
    if (okText) toast(okText);
    return r;
  }

  /** Asks before something is deleted. ledger says what the blockchain keeps. */
  function ask(title, text, ledger, yes) {
    const d = $("#ask");
    $("#askTitle").textContent = title;
    $("#askText").textContent = text;
    $("#askLedger").textContent = ledger;
    $("#askYes").textContent = yes || "Delete";
    d.returnValue = "";
    d.showModal();
    return new Promise((res) => d.addEventListener("close", () => res(d.returnValue === "yes"), { once: true }));
  }

  /** Several deletions one after the other; stops at the first that fails. */
  async function each(action, list, okText) {
    for (const body of list) if (!(await act(action, body)).ok) return;
    toast(okText);
  }

  function toast(text, bad) {
    let t = $("#toast");
    if (!t) {
      t = document.createElement("div");
      t.id = "toast";
      document.body.appendChild(t);
    }
    t.textContent = text;
    t.className = bad ? "show bad" : "show";
    clearTimeout(toast.timer);
    toast.timer = setTimeout(() => (t.className = ""), bad ? 6000 : 2800);
  }

  // ---------------------------------------------------------------- lookups

  const type = (id) => S.types.find((t) => t.id === id) || { id, title: id, fields: [], domain: "" };
  const org = (id) => S.orgs.find((o) => o.id === id);
  const wallet = (id) => S.wallets.find((w) => w.id === id);
  const label = (f) => S.types.flatMap((t) => t.fields).find((x) => x.id === f)?.label || f;
  const issuers = () => S.orgs.filter((o) => o.role === "issuer");
  const verifiers = () => S.orgs.filter((o) => o.role === "verifier");

  /** Credential types grouped by domain, for a select. */
  const typeOptions = (types) => [...new Set(types.map((t) => t.domain))].map((d) => `<optgroup label="${esc(cap(d))}">
    ${types.filter((t) => t.domain === d).map((t) => `<option value="${esc(t.id)}">${esc(t.title)}</option>`).join("")}</optgroup>`).join("");

  /** The right kind of input for a field, so a wrong value is hard to type. The server checks it again. */
  function fieldInput(f, value) {
    const at = `name="${esc(f.id)}" required`;
    if (f.kind === "choice") {
      return `<select ${at}><option value="">Choose</option>${f.options.map((o) => `<option ${o === value ? "selected" : ""}>${esc(o)}</option>`).join("")}</select>`;
    }
    if (f.kind === "pastDate") {
      const now = new Date();
      const today = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}-${String(now.getDate()).padStart(2, "0")}`;
      return `<input ${at} type="date" min="1900-01-01" max="${today}" value="${esc(value)}">`;
    }
    const mode = { year: "numeric", amount: "decimal", percent: "decimal", cgpa: "decimal" }[f.kind];
    return `<input ${at} ${mode ? `inputmode="${mode}"` : ""} placeholder="${esc(f.example)}" value="${esc(value)}" maxlength="60">`;
  }

  function fillSelect(el, items, key, empty) {
    const keep = sel[key] || el.value;
    el.innerHTML = items.length ? items.map(([v, t, g]) => `<option value="${esc(v)}">${esc(t)}</option>`).join("")
      : `<option value="">${esc(empty)}</option>`;
    if (items.some(([v]) => v === keep)) el.value = keep;
    sel[key] = el.value;
  }

  function verdictHtml(r) {
    return `<div class="verdict ${r.accepted ? "valid" : "invalid"}"><div class="vi">${r.accepted ? "&#10003;" : "&#10007;"}</div>
      <div><div class="vt">${esc(r.headline)}</div><div class="vsub">${esc(r.reason)}</div></div></div>`;
  }

  const checks = (list) => window.ppssiChecks ? window.ppssiChecks(list || []) : "";
  const timings = (list) => (list && list.length ? `<div class="timings">${list.map((t) => `${esc(t.what)}: ${t.ms} ms`).join(" · ")}</div>` : "");
  const empty = (text) => `<div class="empty">${esc(text)}</div>`;
  const statusBadge = (s) => {
    const cls = { approved: "ok", issued: "ok", active: "ok", answered: "info", open: "wait", pending: "wait",
      rejected: "bad", withdrawn: "bad", revoked: "bad", "reported lost": "bad" }[s] || "wait";
    return `<span class="badge ${cls}">${esc(String(s).toUpperCase())}</span>`;
  };

  // ---------------------------------------------------------------- render

  function render() {
    if (!S) return;
    $$("[data-ledger]").forEach((e) => (e.innerHTML = `<span class="dot-live"></span>${esc(S.ethereum ? "Ethereum" : "In-memory ledger")} · ${S.txCount} transactions${S.storage && S.storage.saved ? " · saved" : S.storage ? " · not saved" : ""}`));
    if (S.storage) $$("[data-ledger]").forEach((e) => (e.title = S.storage.saved ? `Saved in ${S.storage.file}` : S.storage.notice));
    if (S.storage && S.storage.notice && S.storage.notice !== render.notice) toast(S.storage.notice, true);
    render.notice = S.storage && S.storage.notice;
    renderKpis();
    renderConsortium();
    renderAuthority();
    renderOrg();
    renderWallet();
    renderVerifier();
    renderForge();
    renderTx();
    localStorage.setItem("ppssi-acting-as", JSON.stringify({ da: sel.da, org: sel.org, w: sel.w, v: sel.v }));
    window.ppssiSteps.render(S, sel);
  }

  function renderKpis() {
    const answered = S.verifyRequests.filter((r) => r.status === "answered");
    const html = [
      ["Domains", S.domains.length, ""],
      ["Organisations", S.orgs.length, ""],
      ["Credentials issued", S.issued.length, ""],
      ["Verified", answered.filter((r) => r.result && r.result.accepted).length, "good"],
      ["Rejected", answered.filter((r) => r.result && !r.result.accepted).length, "bad"],
      ["Revoked", S.issued.filter((c) => c.status !== "active").length, ""],
      ["Ledger transactions", S.txCount, ""],
    ].map(([k, v, c]) => `<div class="kpi ${v ? c : ""}"><div class="k">${k}</div><div class="v">${v}</div></div>`).join("");
    $("#kpis2").innerHTML = html;
    $("#typeCount").textContent = S.types.length;
  }

  // ---- consortium

  function renderConsortium() {
    $("#domainTable").innerHTML = `<tr><th>Domain</th><th>Domain DID</th><th>Authority account</th><th>Credential types</th><th>Status</th><th></th></tr>` +
      S.domains.map((d) => `<tr><td><b>${esc(cap(d.id))}</b></td><td class="mono">${esc(d.did)}</td><td class="mono">${esc(short(d.authority))}</td>
        <td>${d.types.map((t) => `<span class="chip seen">${esc(type(t).title)}</span>`).join("") || '<span class="sub">none yet</span>'}</td>
        <td>${d.active ? '<span class="badge ok">ACTIVE</span>' : '<span class="badge bad">SUSPENDED</span>'}</td>
        <td><button class="ghost small" data-dom="${esc(d.id)}" data-active="${d.active ? "" : "1"}">${d.active ? "Suspend" : "Reactivate"}</button>
          <button class="ghost small danger" data-del-domain="${esc(d.id)}">Delete</button></td></tr>`).join("");
    $("#orgTable").innerHTML = S.orgs.length
      ? `<tr><th>Organisation</th><th>Domain</th><th>Role</th><th>DID</th><th>Accredited for</th></tr>` +
        S.orgs.map((o) => `<tr><td><b>${esc(o.name)}</b></td><td>${esc(cap(o.domain))}</td><td>${o.role === "issuer" ? "Issuer" : "Verifier"}</td>
          <td class="mono">${esc(o.did)}</td>
          <td>${o.role === "issuer" ? (o.accredited.map((t) => `<span class="chip seen">${esc(type(t).title)}</span>`).join("") || '<span class="sub">not accredited</span>') : '<span class="sub">n/a</span>'}</td></tr>`).join("")
      : `<tr><td>${empty("No organisations yet. Register one on the Organisation page, or load the sample network.")}</td></tr>`;
  }

  // ---- domain authority

  function renderAuthority() {
    fillSelect($("#daSel"), S.domains.map((d) => [d.id, `${cap(d.id)} authority`]), "da", "No domains");
    const d = S.domains.find((x) => x.id === sel.da);
    if (!d) return;
    const apps = S.applications.filter((a) => a.domain === d.id).sort((a, b) => (a.status === "pending" ? -1 : 0) - (b.status === "pending" ? -1 : 0));
    const waiting = apps.filter((a) => a.status === "pending").length;
    const decided = apps.length - waiting;
    $("#daApps").innerHTML = (decided > 1 ? `<div class="all-row"><span class="sub">${decided} decided</span><button class="ghost small danger" data-del-decided="${esc(d.id)}">Delete decided</button></div>` : "") + (waiting > 1 ? `<div class="all-row"><span class="sub">${waiting} waiting</span><button class="primary small" data-approve-all="${esc(d.id)}">Approve all</button></div>` : "") + (apps.length ? `<table class="tbl">${apps.map((a) => `<tr><td><b>${esc(a.orgName)}</b><div class="sub">${esc(type(a.type).title)} · ${time(a.at)}</div></td>
        <td class="right">${a.status === "pending"
          ? `<button class="primary small" data-decide="${a.id}" data-approve="1">Approve</button> <button class="ghost small" data-decide="${a.id}">Reject</button>`
          : statusBadge(a.status)} <button class="ghost small danger" data-del-app="${a.id}">Delete</button></td></tr>`).join("")}</table>`
      : empty(`No applications yet. Organisations of the ${d.id} domain apply from the Organisation page.`));
    const iss = S.orgs.filter((o) => o.domain === d.id && o.role === "issuer");
    $("#daIssuers").innerHTML = iss.length ? `<table class="tbl">${iss.map((o) => `<tr><td><b>${esc(o.name)}</b><div class="mono sub">${esc(o.did)}</div></td>
        <td class="right">${o.accredited.length ? o.accredited.map((t) => `<span class="chip seen">${esc(type(t).title)}</span>
          <button class="ghost small" data-withdraw="${esc(o.id)}" data-type="${esc(t)}">Withdraw</button>`).join("<br>") : '<span class="sub">not accredited</span>'}</td></tr>`).join("")}</table>`
      : empty("No issuing organisations registered in this domain.");
    $("#daTrustTitle").textContent = `Credentials from other domains that ${cap(d.id)} accepts`;
    $("#daTrust").innerHTML = d.trust.length ? d.trust.map((t) => `<label class="trust-item ${t.trusted ? "on" : ""}">
        <input type="checkbox" data-trust="${esc(t.type)}" data-from="${esc(t.issuerDomain)}" ${t.trusted ? "checked" : ""}>
        <span><b>${esc(type(t.type).title)}</b><small>issued in ${esc(t.issuerDomain)}</small></span>
        <span class="badge ${t.trusted ? "ok" : "wait"}">${t.trusted ? "ACCEPTED" : "NOT ACCEPTED"}</span></label>`).join("")
      : empty("No other domain has credential types yet.");
  }

  // ---- organisation

  function renderOrg() {
    const items = S.orgs.map((o) => [o.id, `${o.name} (${o.domain}, ${o.role})`]);
    fillSelect($("#orgSel"), items, "org", "No organisations yet");
    fillSelect($("#regDomain"), S.domains.filter((d) => d.active).map((d) => [d.id, cap(d.id)]), "regDomain", "No domains");
    $("#orgRegister").hidden = !(sel.regOpen || !S.orgs.length);
    const o = org(sel.org);
    const body = $("#orgBody");
    if (!o) {
      body.innerHTML = "";
      return;
    }
    let html = `<div class="panel id-card"><div class="idc-icon">${o.role === "issuer" ? "&#127891;" : "&#128269;"}</div>
      <div><h3>${esc(o.name)}</h3><div class="sub">${cap(o.domain)} domain · ${o.role === "issuer" ? "issues credentials" : "verifies credentials"}</div>
        <button class="ghost small danger mt-s" data-del-org="${esc(o.id)}">Delete organisation</button></div>
      <dl><dt>DID</dt><dd class="mono">${esc(o.did)}</dd><dt>Account</dt><dd class="mono">${esc(o.address)}</dd></dl></div>`;
    if (o.role === "verifier") {
      html += `<div class="panel mt">${empty("This organisation verifies credentials.")}<div class="center"><button class="primary" data-goto="Verifier" data-v="${esc(o.id)}">Open the Verifier portal</button></div></div>`;
      body.innerHTML = html;
      return;
    }
    const domTypes = S.types.filter((t) => t.domain === o.domain);
    const apps = S.applications.filter((a) => a.org === o.id);
    const canApply = domTypes.filter((t) => !o.accredited.includes(t.id) && !apps.some((a) => a.type === t.id && a.status === "pending"));
    html += `<div class="two even mt"><div class="panel"><div class="panel-head"><h3>Accreditation from the ${esc(o.domain)} authority</h3>
      ${canApply.length > 1 ? `<button class="primary small" data-apply="all">Apply for all ${canApply.length}</button>` : ""}</div>
      ${domTypes.length ? `<table class="tbl">${domTypes.map((t) => {
        const last = apps.filter((a) => a.type === t.id).pop();
        const accredited = o.accredited.includes(t.id);
        const st = accredited ? statusBadge("approved") : last && last.status === "pending" ? statusBadge("pending") : last ? statusBadge(last.status) : '<span class="badge wait">NOT ACCREDITED</span>';
        const btn = !accredited && !(last && last.status === "pending") ? `<button class="ghost small" data-apply="${esc(t.id)}">Apply</button>` : "";
        return `<tr><td><b>${esc(t.title)}</b></td><td>${st}</td><td class="right">${btn}</td></tr>`;
      }).join("")}</table>` : empty("This domain has no credential types.")}
      <div class="hint">Only the domain authority can write accreditation to the TrustRegistry.</div></div>`;
    const reqs = S.issueRequests.filter((r) => r.org === o.id && r.status === "pending");
    html += `<div class="panel"><h3>Certificate requests from holders</h3>${reqs.length ? reqs.map((r) => {
      const t = type(r.type);
      const d = drafts[r.id] || (drafts[r.id] = { name: r.walletName });
      const warn = o.accredited.includes(r.type) ? "" : `<div class="msg bad">You are not accredited for ${esc(t.title)}. You can still sign it, but verifiers check the TrustRegistry and will reject it.</div>`;
      return `<form class="issue-form" data-issue="${r.id}"><div class="if-head"><b>${esc(r.walletName)}</b> asks for a <b>${esc(t.title)}</b><span class="sub"> · ${time(r.at)}</span></div>
        <div class="if-grid">${t.fields.map((f) => `<label class="fld">${esc(f.label)}${fieldInput(f, d[f.id] || "")}</label>`).join("")}</div>
        ${warn}<div class="row-buttons"><button class="primary small">Sign and issue</button> <button type="button" class="ghost small" data-reject-req="${r.id}">Reject</button></div></form>`;
    }).join("") : empty("No pending requests. Holders send requests from their wallet.")}</div></div>`;
    const done = S.issued.filter((c) => c.org === o.id);
    html += `<div class="panel mt"><h3>Credentials issued</h3>${done.length ? `<table class="tbl"><tr><th>Holder</th><th>Credential</th><th>Issued</th><th>Expires</th><th>Status</th><th></th></tr>
      ${done.map((c) => `<tr><td><b>${esc(c.walletName)}</b></td><td>${esc(c.title)}<div class="mono sub">${esc(short(c.id, 22))}</div></td><td>${time(c.at)}</td><td>${esc(c.expires)}</td>
        <td>${statusBadge(c.status)}</td><td class="right">${c.status === "active" ? `<button class="ghost small" data-revoke="${esc(c.id)}" data-by="issuer">Revoke</button>` : ""} <button class="ghost small danger" data-del-cred="${esc(c.id)}" data-by="issuer">Delete</button></td></tr>`).join("")}</table>`
      : empty("Nothing issued yet.")}</div>`;
    body.innerHTML = html;
  }

  // ---- wallet

  function renderWallet() {
    fillSelect($("#wSel"), S.wallets.map((w) => [w.id, w.name]), "w", "No wallets yet");
    const w = wallet(sel.w);
    const body = $("#wBody");
    $("#wDelete").hidden = !w;
    if (!w) {
      body.innerHTML = `<div class="panel">${empty("Create a wallet with your name to start. The wallet makes a secret key that never leaves it.")}</div>`;
      return;
    }
    const creds = w.credentials;
    let html = `<div class="panel"><div class="panel-head"><h3>My credentials</h3><span class="sub">${creds.length} in wallet</span></div>
      ${creds.length ? `<div class="cred-grid">${creds.map((c) => `<div class="cred ${c.status !== "active" ? "off" : ""}">
        <div class="cred-top"><span class="cred-dom">${esc(cap(c.issuerDomain))}</span>${statusBadge(c.status)}</div>
        <div class="cred-title">${esc(c.title)}</div><div class="cred-iss">by ${esc(c.orgName)}</div>
        <dl>${Object.entries(c.claims).map(([k, v]) => `<dt>${esc(label(k))}</dt><dd>${esc(v)}</dd>`).join("")}</dl>
        <div class="cred-foot"><span class="sub">valid to ${esc(c.expires)}</span>
          <span><button class="ghost small" data-pic="${esc(c.id)}">Download picture</button>
          ${c.status === "active" ? `<button class="ghost small" data-revoke="${esc(c.id)}" data-by="holder">Report lost</button>` : ""}
          <button class="ghost small" data-del-cred="${esc(c.id)}" data-by="holder">Delete</button></span></div></div>`).join("")}</div>`
      : empty("No credentials yet. Request one below.")}</div>`;
    const iss = issuers();
    html += `<div class="two even mt"><div class="panel"><h3>Request a credential</h3>
      ${iss.length ? `<form id="reqForm"><label class="fld">Organisation<select id="reqOrg">${iss.map((o) => `<option value="${esc(o.id)}">${esc(o.name)} (${esc(o.domain)})</option>`).join("")}</select></label>
        <label class="fld">Credential<select id="reqType"></select></label><button class="primary">Send request</button>
        <div class="hint">Your wallet makes a new key for this credential and proves it owns it (Schnorr proof). The organisation never sees your master secret.</div></form>`
      : empty("No issuing organisations are registered yet.")}
      ${S.issueRequests.filter((r) => r.wallet === w.id).length ? `<div class="sec-title">My requests</div><table class="tbl">${S.issueRequests.filter((r) => r.wallet === w.id).map((r) =>
        `<tr><td>${esc(type(r.type).title)}<div class="sub">${esc(r.orgName)}</div></td><td class="right">${statusBadge(r.status)} <button class="ghost small danger" data-del-req="${r.id}">Delete</button></td></tr>`).join("")}</table>` : ""}</div>`;
    const open = S.verifyRequests.filter((r) => r.status === "open");
    html += `<div class="panel"><h3>Verification requests</h3>${open.length ? open.map((r) => presentForm(r, w)).join("")
      : empty("No open requests. A verifier creates one on the Verifier page (in real use you scan its QR code).")}
      ${S.verifyRequests.filter((r) => r.wallet === w.id).slice(-4).reverse().map((r) => `<div class="past"><span>${esc(r.verifierName)} · ${esc(type(r.type).title)}</span>
        <span class="badge ${r.result && r.result.accepted ? "ok" : "bad"}">${esc(r.result ? r.result.headline : "")}</span></div>`).join("")}</div></div>`;
    body.innerHTML = html;
    syncReqTypes();
  }

  function presentForm(r, w) {
    const expired = new Date(r.expires) < new Date();
    const usable = w.credentials;
    const pick = usable.find((c) => c.type === r.type && c.status === "active") || usable[0];
    return `<form class="present" data-present="${r.id}">
      <div class="if-head"><b>${esc(r.verifierName)}</b> <span class="sub">(${esc(r.verifierDomain)})</span> asks for a <b>${esc(type(r.type).title)}</b>
        ${expired ? '<span class="badge bad">EXPIRED</span>' : `<span class="sub"> · valid till ${time(r.expires)}</span>`}</div>
      <div class="sub">Wants: ${r.attributes.map((a) => `<span class="chip seen">${esc(label(a))}</span>`).join("")}</div>
      ${usable.length ? `<label class="fld">Answer with<select name="cred">${usable.map((c) => `<option value="${esc(c.id)}" ${pick && c.id === pick.id ? "selected" : ""}>${esc(c.title)} from ${esc(c.orgName)}${c.status !== "active" ? " (" + c.status + ")" : ""}</option>`).join("")}</select></label>
        <div class="consent"></div><button class="primary small">Share proof</button>` : empty("Your wallet has no credential to answer with.")}</form>`;
  }

  function syncConsent(form) {
    const w = wallet(sel.w);
    const r = S.verifyRequests.find((x) => x.id === +form.dataset.present);
    const c = w && w.credentials.find((x) => x.id === form.cred?.value);
    const box = $(".consent", form);
    if (!box || !c || !r) return;
    const keys = Object.keys(c.claims);
    box.innerHTML = `<div class="sec-title">What ${esc(r.verifierName)} will see</div>` + keys.map((k) => {
      const asked = r.attributes.includes(k);
      return `<label class="consent-row"><input type="checkbox" name="share" value="${esc(k)}" ${asked ? "checked disabled" : ""}>
        <span>${esc(label(k))}</span><span class="${asked ? "chip seen" : "chip hidden"}">${esc(c.claims[k])}</span>
        <small>${asked ? "requested" : "kept private unless you tick it"}</small></label>`;
    }).join("") + (r.attributes.some((a) => !keys.includes(a)) ? `<div class="msg bad">This credential does not have every requested detail.</div>` : "");
  }

  function syncReqTypes() {
    const o = $("#reqOrg") && org($("#reqOrg").value);
    if (!o) return;
    $("#reqType").innerHTML = S.types.filter((t) => t.domain === o.domain).map((t) => `<option value="${esc(t.id)}">${esc(t.title)}</option>`).join("");
  }

  // ---- verifier

  function renderVerifier() {
    fillSelect($("#vSel"), verifiers().map((o) => [o.id, `${o.name} (${o.domain})`]), "v", "No verifying organisations yet");
    const v = org(sel.v);
    const body = $("#vBody");
    if (!v) {
      body.innerHTML = `<div class="panel">${empty("Register an organisation with the role 'Verifies certificates' on the Organisation page.")}</div>`;
      return;
    }
    const keepType = sel.vrType || $("#vrType")?.value;
    sel.vrType = "";
    let html = `<div class="two even"><div class="panel"><h3>Ask a holder for proof</h3><form id="vrForm">
      <label class="fld">Credential needed<select id="vrType">${typeOptions(S.types)}</select></label>
      <div class="sec-title">Details you need</div><div id="vrFields" class="field-checks"></div>
      <button class="primary">Create request</button>
      <div class="hint">The request carries ${esc(v.name)}'s DID and a fresh single-use nonce that expires in 5 minutes. The holder answers from their wallet.</div></form></div>
      <div class="panel"><h3>Check a certificate picture</h3>
      <label class="drop small-drop"><input type="file" id="vFile" accept="image/png" hidden><b>Choose a certificate PNG</b><small>Downloaded from a wallet, or edited on the Attack tests page</small></label>
      <div id="vPhoto"></div></div></div>`;
    const reqs = S.verifyRequests.filter((r) => r.verifier === v.id).slice().reverse();
    html += `<div class="panel mt"><div class="panel-head"><h3>Requests and results</h3>${reqs.length > 1 ? `<button class="ghost small danger" data-del-results="${esc(v.id)}">Delete all</button>` : ""}</div>${reqs.length ? reqs.map((r) => `<div class="vr-item" data-vr="${r.id}">
      <div class="if-head"><b>${esc(type(r.type).title)}</b> <span class="sub">· ${r.attributes.map(label).join(", ")} · ${time(r.at)}</span> ${statusBadge(r.status)}
        <button class="ghost small danger push" data-del-vr="${r.id}">Delete</button></div>
      ${r.status === "open" ? `<div class="sub">Waiting for a holder · nonce <span class="mono">${esc(short(r.nonce, 12))}</span> · expires ${time(r.expires)}</div>`
        : `<div class="sub">Answered by ${esc(r.walletName)}</div>${verdictHtml(r.result)}
        ${Object.keys(r.result.disclosed || {}).length ? `<div class="sec-title">${r.result.accepted ? "Received" : "Received, but not accepted"}</div>${Object.entries(r.result.disclosed).map(([k, x]) => `<span class="chip seen">${esc(label(k))}: ${esc(x)}</span>`).join("")}` : ""}
        <details><summary>Verifier checks</summary>${checks(r.result.checks)}${timings(r.result.timings)}</details>`}</div>`).join("")
      : empty("No requests yet.")}</div>`;
    body.innerHTML = html;
    if (keepType && S.types.some((t) => t.id === keepType)) $("#vrType").value = keepType;
    syncVrFields();
  }

  function syncVrFields() {
    const t = type($("#vrType").value);
    $("#vrFields").innerHTML = t.fields.map((f, i) => `<label><input type="checkbox" value="${esc(f.id)}" ${i === Math.min(2, t.fields.length - 1) ? "checked" : ""}> ${esc(f.label)}</label>`).join("");
  }

  function photoResult(r, target) {
    if (!r.ok) {
      target.innerHTML = `<div class="msg bad">${esc(r.error)}</div>`;
      return;
    }
    target.innerHTML = verdictHtml(r) + (r.issuerName ? `<div class="sub">Issuer in the security strip: <b>${esc(r.issuerName)}</b></div>` : "") +
      `<img class="cert-img" src="data:image/png;base64,${r.markedPng}" alt="checked certificate">
      <details open><summary>Checks</summary>${checks(r.checks)}</details>`;
  }

  // ---- attack tests: forgery

  function renderForge() {
    const keep = $("#fCert").value;
    const certs = S.issued;
    $("#fCert").innerHTML = certs.length ? certs.map((c) => `<option value="${esc(c.id)}">${esc(c.title)} of ${esc(c.walletName)} (${esc(c.orgName)})</option>`).join("")
      : '<option value="">Issue a credential first</option>';
    if (certs.some((c) => c.id === keep)) $("#fCert").value = keep;
    fillSelect($("#fVerifier"), verifiers().map((o) => [o.id, o.name]), "fv", "No verifiers");
    syncForgeFields();
  }

  function syncForgeFields() {
    const c = S.issued.find((x) => x.id === $("#fCert").value);
    const keep = $("#fField").value;
    $("#fField").innerHTML = c ? Object.keys(c.claims).map((k) => `<option value="${esc(k)}">${esc(label(k))} (${esc(c.claims[k])})</option>`).join("") : "";
    if (c && keep in c.claims) $("#fField").value = keep;
  }

  async function forge() {
    const id = $("#fCert").value, field = $("#fField").value, value = $("#fValue").value.trim(), v = sel.fv;
    if (!id || !v) return toast("Issue a credential and register a verifier first.", true);
    const cert = await api("certificate", { credential: id });
    if (!cert.ok) return toast(cert.error, true);
    const img = await new Promise((res) => {
      const i = new Image();
      i.onload = () => res(i);
      i.src = "data:image/png;base64," + cert.png;
    });
    const cv = $("#forgeCanvas");
    cv.width = img.width;
    cv.height = img.height;
    const g = cv.getContext("2d");
    g.drawImage(img, 0, 0);
    const box = cert.boxes[field];
    if (value && box) {
      const [x, y, w, h] = box;
      g.fillStyle = "#ffffff";
      g.fillRect(x, y, w, h);
      g.fillStyle = "#1f2937";
      g.font = `bold ${Math.round(h * 0.62)}px Georgia, serif`;
      g.textAlign = "center";
      g.textBaseline = "middle";
      g.fillText(value, x + w / 2, y + h / 2);
    }
    const url = cv.toDataURL("image/png");
    const r = await api("photo", { org: v, image: url });
    $("#fResult").innerHTML = `<div class="forge-out"><div><div class="sec-title">${value ? "Edited picture sent" : "Unedited picture sent"}</div>
      <img class="cert-img" src="${url}" alt="sent picture"><a class="btn ghost small" download="${esc(value ? "edited-" + cert.file : cert.file)}" href="${url}">Download</a></div><div class="fr"></div></div>`;
    photoResult(r, $("#fResult .fr"));
    if (r.ok) act("state");
  }

  // ---- blockchain

  function renderTx() {
    $("#txTable").innerHTML = `<tr><th>#</th><th>Time</th><th>Contract</th><th>Function</th><th>Sent by</th><th class="code-only">Called from</th><th>Arguments</th><th>Result</th><th>ms</th></tr>` +
      (S.transactions.length ? S.transactions.map((x) => `<tr class="${x.ok ? "" : "fail"}"><td>${x.n}</td><td>${time(x.at)}</td><td><b>${esc(x.contract)}</b></td>
        <td class="mono">${esc(x.function)}</td><td>${esc(x.from)}</td>
        <td class="code-only">${x.caller ? `<button class="src" data-src="${esc(x.caller.split(".").at(-2))}.java:${x.callerLine}" title="Show the line that sent it">${esc(x.caller.split(".").slice(-2).join("."))}:${x.callerLine}</button>` : ""}</td><td class="mono args">${esc(x.args)}</td>
        <td>${x.ok ? '<span class="badge ok">OK</span>' : `<span class="badge bad" title="${esc(x.error)}">REVERTED</span><div class="sub">${esc(x.error)}</div>`}</td><td>${x.ms}</td></tr>`).join("")
        : `<tr><td colspan="9">${empty("No transactions yet.")}</td></tr>`);
  }

  // ---------------------------------------------------------------- sample network

  async function seed() {
    const b = $("#seedBtn");
    b.disabled = true;
    const plan = [
      ["JNTU Anantapur", "education", "issuer"], ["City Care Hospital", "healthcare", "issuer"],
      ["District Revenue Office", "government", "issuer"], ["Star Bank", "finance", "issuer"],
      ["SBI Loan Desk", "finance", "verifier"], ["Govt Recruitment Board", "government", "verifier"],
      ["Bluepeak Infotech HR", "employment", "verifier"], ["Lakeview University Admissions", "education", "verifier"],
      ["SafeHarbour Health Insurance", "insurance", "verifier"], ["State Scholarship Office", "government", "verifier"],
      ["Visa Application Office", "government", "verifier"], ["GreenNest Home Loans", "finance", "verifier"],
    ];
    for (const domain of new Set(plan.map((x) => x[1]))) { // employers and insurers are domains of their own
      if (!S.domains.some((d) => d.id === domain) && !(await act("admit-domain", { domain })).ok) return (b.disabled = false);
    }
    const ids = {};
    for (const [name, domain, role] of plan) {
      const known = S.orgs.find((o) => o.name === name && o.domain === domain && o.role === role);
      if (known) {
        ids[name] = known.id;
        continue;
      }
      const r = await act("register", { name, domain, role });
      if (!r.ok) return (b.disabled = false);
      ids[name] = r.created;
    }
    const mine = Object.values(ids);
    for (const o of issuers().filter((o) => mine.includes(o.id))) await act("apply", { org: o.id, type: "all" });
    for (const a of S.applications.filter((a) => a.status === "pending" && mine.includes(a.org))) await act("decide", { application: a.id, approve: true });
    // what the verifiers of each domain would really ask for from the other domains
    const accepts = {
      finance: ["DegreeCredential", "MarksMemoCredential", "BonafideCredential", "CitizenIdCredential", "IncomeCredential", "ResidenceCredential"],
      government: ["DegreeCredential", "ProvisionalCredential", "MarksMemoCredential", "StudyConductCredential", "MedicalFitnessCredential",
        "DisabilityCredential", "BankAccountCredential", "BonafideCredential", "VaccinationCredential", "BalanceCredential"],
      employment: ["DegreeCredential", "ProvisionalCredential", "MarksMemoCredential", "StudyConductCredential", "CitizenIdCredential", "MedicalFitnessCredential"],
      education: ["IncomeCredential", "ResidenceCredential", "CitizenIdCredential", "BirthCredential"],
      insurance: ["DischargeCredential", "MedicalFitnessCredential", "DisabilityCredential", "BloodGroupCredential", "CitizenIdCredential", "BankAccountCredential"],
    };
    for (const [domain, types] of Object.entries(accepts)) {
      for (const t of types) {
        const rule = S.domains.find((d) => d.id === domain).trust.find((x) => x.type === t);
        if (rule && !rule.trusted) await act("trust", { domain, issuerDomain: rule.issuerDomain, type: t, trusted: true });
      }
    }
    if (!S.wallets.some((w) => w.name === "Ravi Kumar")) await act("wallet", { name: "Ravi Kumar" });
    b.disabled = false;
    toast(`Sample network ready: ${S.txCount} transactions on the ledger`);
  }

  // ---------------------------------------------------------------- events

  function wire() {
    $("#admitForm").onsubmit = (e) => {
      e.preventDefault();
      act("admit-domain", { domain: $("#admitName").value }, "Domain admitted").then((r) => r.ok && ($("#admitName").value = ""));
    };
    $("#resetAll").onclick = async () => {
      if (await ask("Reset the whole network?", "Every organisation, wallet, certificate, request and result is deleted, also from the saved file. This cannot be undone.",
        "The local ledger starts again from zero.", "Reset network")) act("reset", {}, "Network reset");
    };
    $("#wDelete").onclick = async () => {
      const w = wallet(sel.w);
      if (await ask(`Delete the wallet of ${w.name}?`, `${w.credentials.length} certificate(s) in it and its secret key are erased. This cannot be undone.`,
        "Active certificates are reported lost on the RevocationRegistry first, so no copy of them is accepted.")) act("delete-wallet", { wallet: w.id }, "Wallet deleted");
    };
    $("#seedBtn").onclick = seed;
    $("#daSel").onchange = (e) => ((sel.da = e.target.value), render());
    $("#orgSel").onchange = (e) => ((sel.org = e.target.value), render());
    $("#wSel").onchange = (e) => ((sel.w = e.target.value), render());
    $("#vSel").onchange = (e) => ((sel.v = e.target.value), render());
    $("#fVerifier").onchange = (e) => (sel.fv = e.target.value);
    $("#regDomain").onchange = (e) => (sel.regDomain = e.target.value);
    $("#orgNewBtn").onclick = () => ((sel.regOpen = $("#orgRegister").hidden), ($("#orgRegister").hidden = !sel.regOpen));
    $("#regForm").onsubmit = async (e) => {
      e.preventDefault();
      const r = await act("register", { name: $("#regName").value, domain: $("#regDomain").value, role: $("#regRole").value });
      if (r.ok) {
        sel.org = r.created;
        $("#regName").value = "";
        sel.regOpen = false;
        render();
        toast(`Registered. DID written to the DIDRegistry (${r.timings[0].ms} ms)`);
      }
    };
    $("#wForm").onsubmit = async (e) => {
      e.preventDefault();
      const r = await act("wallet", { name: $("#wName").value });
      if (r.ok) {
        sel.w = r.created;
        $("#wName").value = "";
        render();
      }
    };
    $("#fCert").onchange = syncForgeFields;
    $("#fGo").onclick = forge;

    document.addEventListener("click", async (e) => {
      const t = e.target.closest("button, [data-goto]");
      if (!t) return;
      const d = t.dataset;
      if (d.dom) act("domain-active", { domain: d.dom, active: !!d.active });
      else if (d.decide) act("decide", { application: +d.decide, approve: !!d.approve }, d.approve ? "Accreditation written to the TrustRegistry" : "Application rejected");
      else if (d.approveAll) {
        const list = S.applications.filter((a) => a.domain === d.approveAll && a.status === "pending");
        for (const a of list) await act("decide", { application: a.id, approve: true });
        toast(`${list.length} accreditations written to the TrustRegistry`);
      } else if (d.withdraw) act("withdraw", { org: d.withdraw, type: d.type }, "Accreditation withdrawn");
      else if (d.apply) act("apply", { org: sel.org, type: d.apply }, d.apply === "all" ? "Applications sent to the domain authority" : "Application sent to the domain authority");
      else if (d.rejectReq) act("issue", { request: +d.rejectReq, approve: false }, "Request rejected");
      else if (d.revoke) {
        const r = await act("revoke", { credential: d.revoke, by: d.by }, d.by === "holder" ? "Reported lost on the RevocationRegistry" : "Revoked on the RevocationRegistry");
        return r;
      } else if (d.delDomain) {
        if (await ask(`Delete the ${d.delDomain} domain?`, "It disappears from the portals. It must have no organisations.",
          "On the TrustRegistry it stays as suspended. Admitting the same name later brings it back with its trust rules.")) act("delete-domain", { domain: d.delDomain }, "Domain deleted");
      } else if (d.delOrg) {
        const o = org(d.delOrg), n = S.issued.filter((c) => c.org === o.id).length;
        if (await ask(`Delete ${o.name}?`, `Its keys, applications and requests are erased${n ? `, and the ${n} certificate(s) it issued, also from the holders' wallets` : ""}. This cannot be undone.`,
          "Its DID stays on the DIDRegistry as deactivated, so nothing it signed is accepted any more.")) act("delete-org", { org: o.id }, "Organisation deleted, DID deactivated");
      } else if (d.delCred) {
        const c = S.issued.find((x) => x.id === d.delCred);
        if (await ask(`Delete this ${c.title}?`, `The certificate of ${c.walletName} from ${c.orgName} is erased from the wallet and from the organisation's list. This cannot be undone.`,
          c.status === "active" ? "It is cancelled on the RevocationRegistry first, so a downloaded copy is not accepted either." : "Its cancellation stays on the RevocationRegistry."))
          act("delete-credential", { credential: c.id, by: d.by }, "Certificate deleted");
      } else if (d.delApp) act("delete-application", { application: +d.delApp }, "Application deleted. The TrustRegistry did not change");
      else if (d.delReq) act("delete-request", { request: +d.delReq }, "Request deleted");
      else if (d.delVr) act("delete-verify-request", { request: +d.delVr }, "Deleted");
      else if (d.delDecided) {
        const list = S.applications.filter((a) => a.domain === d.delDecided && a.status !== "pending");
        if (await ask(`Delete ${list.length} decided applications?`, "Only the list is cleared. The organisations stay accredited.", "The TrustRegistry does not change."))
          each("delete-application", list.map((a) => ({ application: a.id })), "Applications deleted");
      } else if (d.delResults) {
        const list = S.verifyRequests.filter((r) => r.verifier === d.delResults);
        if (await ask(`Delete all ${list.length} requests and results?`, `The details ${org(d.delResults).name} received are erased. This cannot be undone.`, "Nothing about them is on the ledger."))
          each("delete-verify-request", list.map((r) => ({ request: r.id })), "Requests and results deleted");
      } else if (d.pic) {
        const r = await api("certificate", { credential: d.pic });
        if (!r.ok) return toast(r.error, true);
        const a = document.createElement("a");
        a.href = "data:image/png;base64," + r.png;
        a.download = r.file;
        a.click();
      } else if (d.goto) {
        if (d.v) sel.v = d.v;
        render();
        window.ppssiGo($(`.page[data-title="${d.goto}"]`));
      }
    });

    document.addEventListener("submit", async (e) => {
      const f = e.target;
      if (f.dataset.issue) {
        e.preventDefault();
        const claims = Object.fromEntries([...new FormData(f)].map(([k, v]) => [k, String(v).trim()]));
        const r = await act("issue", { request: +f.dataset.issue, claims });
        if (r.ok) {
          delete drafts[f.dataset.issue];
          toast(`Signed and delivered: ${r.timings.map((t) => `${t.what} ${t.ms} ms`).join(", ")}`);
        }
      } else if (f.dataset.present) {
        e.preventDefault();
        const extra = $$('input[name="share"]:checked:not(:disabled)', f).map((x) => x.value);
        const r = await act("respond", { request: +f.dataset.present, wallet: sel.w, credential: f.cred.value, extra });
        if (r.ok) toast(`${r.result.headline}: see the result on the Verifier page`, !r.result.accepted);
      } else if (f.id === "reqForm") {
        e.preventDefault();
        act("request-credential", { wallet: sel.w, org: $("#reqOrg").value, type: $("#reqType").value }, "Request sent with proof of key possession");
      } else if (f.id === "vrForm") {
        e.preventDefault();
        const attributes = $$("#vrFields input:checked").map((x) => x.value);
        act("verify-request", { org: sel.v, type: $("#vrType").value, attributes }, "Request created with a fresh nonce");
      }
    });

    document.addEventListener("input", (e) => {
      const f = e.target.closest("form[data-issue]");
      if (f) (drafts[f.dataset.issue] ||= {})[e.target.name] = e.target.value;
    });

    document.addEventListener("change", async (e) => {
      const t = e.target;
      if (t.id === "reqOrg") syncReqTypes();
      else if (t.id === "vrType") syncVrFields();
      else if (t.dataset.trust) act("trust", { domain: sel.da, issuerDomain: t.dataset.from, type: t.dataset.trust, trusted: t.checked },
        t.checked ? "Trust rule written to the TrustRegistry" : "Trust rule removed");
      else if (t.name === "cred") syncConsent(t.form);
      else if (t.id === "vFile" && t.files[0]) {
        const url = await new Promise((res) => {
          const rd = new FileReader();
          rd.onload = () => res(rd.result);
          rd.readAsDataURL(t.files[0]);
        });
        t.value = "";
        $("#vPhoto").innerHTML = '<div class="sub">Checking…</div>';
        const r = await api("photo", { org: sel.v, image: url });
        photoResult(r, $("#vPhoto"));
        const keep = $("#vPhoto").innerHTML;
        if (r.ok) await act("state");
        $("#vPhoto").innerHTML = keep;
      }
    });

    // keep consent views in sync after each render, and refresh when a portal page is opened
    new MutationObserver(() => $$("form[data-present]").forEach((f) => !$(".consent", f)?.childElementCount && syncConsent(f)))
      .observe($("#wBody"), { childList: true });
    document.addEventListener("ppssi:page", () => act("state"));
  }

  // the step bar sends the person to a page with the right party and certificate type chosen
  window.ppssiChoose = (choice) => {
    Object.assign(sel, choice);
    render();
  };

  wire();
  act("state");
})();
