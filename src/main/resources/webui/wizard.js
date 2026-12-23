// PPSSI-CDA dashboard. Plain JavaScript: every result comes from the Java server (src/main/java/webui).
"use strict";

const P = (d) => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">${d}</svg>`;
const ICONS = {
  college: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 3 1 8.5 12 14l9-4.5V16h2V8.5L12 3z"/><path d="M5 12.2V16c0 1.9 3.1 3.5 7 3.5s7-1.6 7-3.5v-3.8l-7 3.5-7-3.5z"/></svg>',
  student: '<svg viewBox="0 0 24 24" fill="currentColor"><circle cx="12" cy="7.5" r="4"/><path d="M4 21c0-4.4 3.6-7.5 8-7.5s8 3.1 8 7.5H4z"/></svg>',
  bank: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 2 2 7v2h20V7L12 2z"/><path d="M4 10h3v8H4zm6.5 0h3v8h-3zM17 10h3v8h-3zM2 19h20v3H2z"/></svg>',
  grid: P('<rect x="3" y="3" width="7" height="7" rx="1.5"/><rect x="14" y="3" width="7" height="7" rx="1.5"/><rect x="3" y="14" width="7" height="7" rx="1.5"/><rect x="14" y="14" width="7" height="7" rx="1.5"/>'),
  network: P('<circle cx="12" cy="5" r="2.5"/><circle cx="5" cy="19" r="2.5"/><circle cx="19" cy="19" r="2.5"/><path d="M12 7.5v4M12 11.5 6.5 17M12 11.5l5.5 5.5"/>'),
  globe: P('<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c2.5 2.7 3.8 5.7 3.8 9s-1.3 6.3-3.8 9c-2.5-2.7-3.8-5.7-3.8-9S9.5 5.7 12 3z"/>'),
  id: P('<rect x="3" y="5" width="18" height="14" rx="2"/><circle cx="9" cy="11" r="2.2"/><path d="M5.8 16c.6-1.6 1.8-2.4 3.2-2.4s2.6.8 3.2 2.4M14.5 10h4M14.5 13.5h3"/>'),
  link: P('<path d="M10 14a4.5 4.5 0 0 0 6.4 0l3-3a4.5 4.5 0 0 0-6.4-6.4l-1 1"/><path d="M14 10a4.5 4.5 0 0 0-6.4 0l-3 3a4.5 4.5 0 0 0 6.4 6.4l1-1"/>'),
  lock: P('<rect x="4.5" y="10.5" width="15" height="10" rx="2"/><path d="M8 10.5V7.5a4 4 0 0 1 8 0v3"/>'),
  ban: P('<circle cx="12" cy="12" r="9"/><path d="M5.6 5.6l12.8 12.8"/>'),
  image: P('<rect x="3" y="4" width="18" height="16" rx="2"/><circle cx="8.5" cy="9.5" r="1.8"/><path d="M21 16l-5-5-9 9"/>'),
  shield: P('<path d="M12 3l8 3v6c0 4.5-3.3 8.3-8 9-4.7-.7-8-4.5-8-9V6l8-3z"/><path d="M8.5 12l2.5 2.5 4.5-5"/>'),
  chart: P('<path d="M4 20V10M10 20V4M16 20v-7M22 20H2"/>'),
  upload: P('<path d="M12 16V4M7 9l5-5 5 5"/><path d="M4 16v3a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-3"/>'),
  flow: P('<rect x="3" y="3" width="7" height="5" rx="1.5"/><rect x="14" y="16" width="7" height="5" rx="1.5"/><path d="M6.5 8v4.5h11V16"/><path d="M15 13.5l2.5 2.5 2.5-2.5"/>'),
  code: P('<path d="M8 7l-5 5 5 5M16 7l5 5-5 5M13.5 4l-3 16"/>'),
  plus: P('<rect x="3" y="3" width="18" height="18" rx="4"/><path d="M12 8v8M8 12h8"/>'),
};

const STEP_TITLES = {
  1: "Domains admitted, parameters published",
  2: "Organisations registered, trust rule set",
  3: "Degree issued to wallet",
  4: "Cross-domain verification",
  5: "Repeat visit is unlinkable",
  6: "Untrusted domain refused",
  7: "Replayed / forwarded proof",
  8: "Degree altered to PhD",
  9: "Fake university",
  10: "College revokes wrong certificate",
  11: "Student reports lost certificate",
  12: "Re-issued certificate accepted",
};

const SHORT = { 5: "New pseudonym on every visit", 6: "Health certificate refused by finance", 7: "Replay and forwarding refused",
  8: "Altered degree refused", 9: "Fake university refused", 10: "Revoked certificate refused",
  11: "Lost certificate refused", 12: "New certificate accepted" };

const FIELD_LABEL = { name: "Name", rollNumber: "Roll number", degree: "Degree", graduationYear: "Year",
  issuer: "Issuer", expirationDate: "Expiry", "picture size": "Image size" };

// Results table: feature -> page index where it is shown.
const RESULTS = [
  { key: "setup", label: "Multi-domain network with W3C DIDs", page: 3 },
  { key: "issue", label: "Signed W3C Verifiable Credential", page: 4 },
  { key: "verify", label: "Cross-domain verification", page: 5 },
  { key: "disclose", label: "Selective disclosure", page: 5 },
  { key: "photoValid", label: "Genuine certificate image accepted", page: 6 },
  { key: "photoTamper", label: "Edited certificate image detected", page: 6 },
  { key: "photoFake", label: "Unsigned / fake image rejected", page: 6 },
  { key: "s5", label: "Unlinkable presentations", page: 7 },
  { key: "s6", label: "Per-domain trust rules", page: 7 },
  { key: "s7", label: "Replay protection", page: 7 },
  { key: "s8", label: "Tamper detection", page: 7 },
  { key: "s9", label: "Fake issuer rejection", page: 7 },
  { key: "s10", label: "Issuer revocation", page: 7 },
  { key: "s11", label: "Holder revocation (lost)", page: 7 },
  { key: "s12", label: "Re-issue after revocation", page: 7 },
];

const $ = (sel, el = document) => el.querySelector(sel);
const $$ = (sel, el = document) => [...el.querySelectorAll(sel)];
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));

const state = {
  page: 0, nextStep: 1, cert: null, forged: null, results: {}, totalMs: 0,
  stats: { domains: 0, issued: 0, verified: 0, blocked: 0, revoked: 0 },
};

async function post(path, body) {
  try {
    const res = await fetch(path, { method: "POST", headers: { "Content-Type": "application/json" },
      body: body ? JSON.stringify(body) : "" });
    return await res.json();
  } catch (e) {
    return { ok: false, error: "Server not reachable: " + e.message };
  }
}

function record(key, ok, text) {
  state.results[key] = { ok, text };
  renderResults();
}

function addTime(timings) {
  for (const t of timings || []) state.totalMs += t.ms;
}

function bump(k, n = 1) {
  state.stats[k] += n;
  renderKpis();
}

// ---------------------------------------------------------------- navigation

const pages = $$(".page");

function buildNav() {
  $("#stepper").innerHTML = pages.map((p, i) =>
    `<button class="nav-item" data-page="${i}"><span class="ni">${ICONS[p.dataset.icon] || ""}</span>
      <span>${esc(p.dataset.title)}</span><span class="nn">${i + 1}</span></button>`).join("");
  $("#stepper").addEventListener("click", (e) => {
    const b = e.target.closest(".nav-item");
    if (b) go(+b.dataset.page);
  });
}

function go(i) {
  state.page = Math.max(0, Math.min(pages.length - 1, i));
  pages.forEach((p, k) => (p.hidden = k !== state.page));
  $$(".nav-item").forEach((d, k) => {
    d.classList.toggle("active", k === state.page);
    d.classList.toggle("done", k < state.page);
  });
  $("#prev").disabled = state.page === 0;
  $("#next").hidden = state.page === pages.length - 1;
  $("#crumb").textContent = `Step ${state.page + 1} of ${pages.length}`;
  $("#pageTitle").textContent = pages[state.page].dataset.title;
  refreshCertBlocks();
  window.scrollTo({ top: 0 });
  history.replaceState(null, "", `#${state.page + 1}`);
}

window.ppssiGo = (el) => go(pages.indexOf(el));

function refreshCertBlocks() {
  const has = !!state.cert;
  $$(".need-cert").forEach((e) => (e.hidden = has));
  $$(".has-cert").forEach((e) => (e.hidden = !has));
}

// ---------------------------------------------------------------- KPIs

function renderKpis() {
  const s = state.stats;
  const html = [
    ["Domains", s.domains, ""],
    ["Certificates issued", s.issued, ""],
    ["Verifications", s.verified, "good"],
    ["Threats blocked", s.blocked, "bad"],
    ["Revoked", s.revoked, ""],
  ].map(([k, v, c]) => `<div class="kpi ${v ? c : ""}"><div class="k">${k}</div><div class="v">${v}</div></div>`).join("");
  $("#kpis").innerHTML = html;
  $("#kpis2").innerHTML = html;
}

// ---------------------------------------------------------------- scenario tests

function stepCard(n) {
  let card = $(`#step-${n}`);
  if (!card) {
    const holder = $$(".step-cards").find((h) => h.dataset.steps.split(",").includes(String(n)));
    card = document.createElement("div");
    card.id = `step-${n}`;
    holder.appendChild(card);
  }
  return card;
}

function checksHtml(checks) {
  return `<ul class="checks">${checks.map((c) => `<li><span class="${c.ok ? "ok" : "bad"}">${c.ok ? "&#10003;" : "&#10007;"}</span>
    <span><span class="name">${esc(c.name)}</span> <span class="d">${esc(c.detail)}</span></span></li>`).join("")}</ul>`;
}

function badgeClass(r) {
  if (r.assessment === "info") return "info";
  return r.assessment === "ok" ? "ok" : "bad";
}

function renderStep(n, r) {
  const card = stepCard(n);
  if (!r.ok) {
    card.className = "card error";
    card.innerHTML = `<div class="c-head"><span class="c-title">${esc(STEP_TITLES[n])}</span><span class="badge bad">ERROR</span></div>
      <div class="msg bad">${esc(r.error)}</div>`;
    return;
  }
  let details = "";
  if (r.lines.length) details += `<ul class="lines">${r.lines.map((l) => `<li>${esc(l)}</li>`).join("")}</ul>`;
  if (r.checks.length) details += checksHtml(r.checks);
  if (r.timings.length) details += `<div class="timings">${r.timings.map((t) => `${esc(t.what)}: ${t.ms} ms`).join(" · ")}</div>`;
  card.className = "card";
  card.innerHTML = `<div class="c-head"><span class="c-title">${esc(STEP_TITLES[n])}</span>
      <span class="badge ${badgeClass(r)}">${esc(r.verdict)}</span><span class="c-ms">${r.totalMs.toFixed(0)} ms</span></div>
    ${details ? `<details><summary>Details</summary>${details}</details>` : ""}`;
}

let chain = Promise.resolve();
function runUpTo(last, button) {
  if (button) button.disabled = true;
  chain = chain.then(() => runSteps(last, button));
  return chain;
}

async function runSteps(last, button) {
  for (let n = state.nextStep; n <= last; n++) {
    const c = stepCard(n);
    c.className = "card running";
    c.innerHTML = `<div class="c-head"><span class="c-title">${esc(STEP_TITLES[n])}</span><span class="badge wait">QUEUED</span></div>`;
  }
  if (state.nextStep === 1) await post("/api/ppssi/reset");
  while (state.nextStep <= last) {
    const n = state.nextStep;
    stepCard(n).querySelector(".badge").textContent = "RUNNING";
    const r = await post(`/api/ppssi/step/${n}`, { disclose: ["degree", "graduationYear"] });
    renderStep(n, r);
    if (!r.ok) break;
    state.nextStep++;
    state.totalMs += r.totalMs;
    if (n === 2) {
      state.stats.domains = 3;
      renderKpis();
      record("setup", true, "3 domains · DIDs registered · finance trusts education");
    }
    if (n >= 6 && n <= 11 && r.verdict === "REJECTED") bump("blocked");
    if (n === 10 || n === 11) bump("revoked");
    if (n >= 5) record(`s${n}`, r.assessment === "ok", `${r.verdict} · ${SHORT[n]}`);
    await new Promise((res) => setTimeout(res, 150));
  }
  if (button) button.textContent = "Completed";
}

// ---------------------------------------------------------------- issue

async function issue() {
  const msg = $("#tIssueMsg");
  msg.className = "msg";
  msg.textContent = "Signing...";
  $("#tIssue").disabled = true;
  const r = await post("/api/try/issue", {
    issuer: $("#tIssuer").value,
    claims: { name: $("#tName").value, rollNumber: $("#tRoll").value, degree: $("#tDegree").value,
      graduationYear: $("#tYear").value },
  });
  $("#tIssue").disabled = false;
  if (!r.ok) {
    msg.className = "msg bad";
    msg.textContent = r.error;
    return;
  }
  state.cert = r;
  state.forged = null;
  addTime(r.timings);
  bump("issued");
  const total = r.timings.reduce((a, t) => a + t.ms, 0);
  msg.textContent = `Signed in ${total.toFixed(0)} ms`;
  const src = "data:image/png;base64," + r.certificatePng;
  $("#certEmpty").hidden = true;
  $("#certBody").hidden = false;
  $("#certImg").src = src;
  $("#certDownload").href = src;
  $("#certDownload").hidden = false;
  $("#tIssuedLine").innerHTML = `<span class="pill good">&#10003; Signed</span><span class="pill good">&#10003; Wallet verified</span>
    <span class="pill">${esc(r.issuer)}</span>` +
    (r.accredited ? '<span class="pill good">Accredited</span>' : '<span class="pill warn">Not accredited</span>');
  $("#walletVc").textContent = r.credential;
  $$("#shareList em").forEach((e) => (e.textContent = r.claims[e.dataset.v] || ""));
  $("#tResult").innerHTML = '<div class="empty"><span class="icon">' + ICONS.bank + "</span>Awaiting verification</div>";
  $("#pOriginal").disabled = false;
  $("#fApply").disabled = false;
  $("#fCheck").disabled = true;
  $("#fDownload").hidden = true;
  $("#rResult").innerHTML = "";
  if (r.accredited) record("issue", true, `Issued by ${r.issuerName} · wallet check passed`);
  refreshCertBlocks();
}

// ---------------------------------------------------------------- verify

function verdict(r, sub) {
  return `<div class="verdict ${r.accepted ? "valid" : "invalid"}"><div class="vi">${r.accepted ? "&#10003;" : "&#10007;"}</div>
    <div><div class="vt">${esc(r.headline)}</div><div class="vs">${esc(sub || r.reason)}</div></div></div>`;
}

async function verify() {
  if (!state.cert) return;
  const out = $("#tResult");
  out.innerHTML = '<div class="empty">Verifying...</div>';
  const disclose = $$("#shareList input:checked").map((i) => i.value);
  const r = await post("/api/try/verify", { credentialId: state.cert.credentialId, credential: state.cert.credential, disclose });
  if (!r.ok) {
    out.innerHTML = `<div class="msg bad">${esc(r.error)}</div>`;
    return;
  }
  addTime(r.timings);
  bump(r.accepted ? "verified" : "blocked");
  const seen = Object.entries(r.sees).map(([k, v]) => `<span class="chip seen">${esc(FIELD_LABEL[k] || k)}: ${esc(v)}</span>`).join("") ||
    "<span class='chip hidden'>Validity only</span>";
  const hid = r.hidden.map((k) => `<span class="chip hidden">${esc(FIELD_LABEL[k] || k)}</span>`).join("") || "<span class='chip hidden'>None</span>";
  const ms = r.timings.reduce((a, t) => a + t.ms, 0);
  out.innerHTML = verdict(r, r.accepted ? `Verified by SBI (finance) in ${ms.toFixed(0)} ms` : r.reason) +
    `<div class="sees"><div><h4>Shared</h4>${seen}</div><div><h4>Private</h4>${hid}</div></div>
     ${checksHtml(r.checks)}
     <details class="raw"><summary>Presentation (W3C VP)</summary><pre>${esc(r.presentation)}</pre></details>`;
  record("verify", r.accepted, r.accepted ? "Accepted by SBI (finance) from JNTUA (education)" : r.headline);
  if (r.accepted) record("disclose", true, `Shared: ${Object.keys(r.sees).map((k) => FIELD_LABEL[k]).join(", ") || "none"} · Private: ${r.hidden.map((k) => FIELD_LABEL[k]).join(", ") || "none"}`);
}

// ---------------------------------------------------------------- photo check

async function checkPhoto(dataUrl, target = "#pResult") {
  const out = $(target);
  if (target === "#pResult") {
    $("#pPreview").src = dataUrl;
    $("#pPreview").hidden = false;
  }
  out.innerHTML = '<div class="empty">Analysing image...</div>';
  const r = await post("/api/try/photo", { image: dataUrl });
  if (!r.ok) {
    out.innerHTML = `<div class="msg bad">${esc(r.error)}</div>`;
    return r;
  }
  addTime(r.timings);
  bump(r.accepted ? "verified" : "blocked");
  let html = verdict(r);
  if (target === "#pResult") html += `<img class="cert" src="data:image/png;base64,${r.markedPng}" alt="Analysed image">`;
  if (r.changes.length) {
    html += `<div class="sec-title">Modified regions</div>${r.changes.map((c) =>
      `<span class="chip red">${c.fields.length ? c.fields.map((f) => esc(FIELD_LABEL[f] || f)).join(", ") : "Image region"}</span>`).join("")}`;
  }
  if (Object.keys(r.sees).length) {
    html += `<div class="sec-title">Signed values</div>${Object.entries(r.sees).map(([k, v]) =>
      `<span class="chip seen">${esc(FIELD_LABEL[k] || k)}: ${esc(v)}</span>`).join("")}`;
  }
  html += `<details class="raw"><summary>Verification checks (${r.checks.length})</summary>${checksHtml(r.checks)}</details>`;
  out.innerHTML = html;
  if (r.headline === "VALID") record("photoValid", true, "VALID · signature, trust, revocation and pixels match");
  if (r.headline === "TAMPERED") record("photoTamper", true, `TAMPERED · ${r.changes.map((c) => c.fields.map((f) => FIELD_LABEL[f] || f).join(", ") || "region").join("; ")} flagged`);
  if (r.headline === "FAKE" || r.headline === "UNTRUSTED ISSUER") record("photoFake", true, `${r.headline} · rejected`);
  return r;
}

function fileToDataUrl(file) {
  return new Promise((res, rej) => {
    const fr = new FileReader();
    fr.onload = () => res(fr.result);
    fr.onerror = rej;
    fr.readAsDataURL(file);
  });
}

function loadImage(src) {
  return new Promise((res, rej) => {
    const img = new Image();
    img.onload = () => res(img);
    img.onerror = rej;
    img.src = src;
  });
}

// Paints a new value over one field of the issued image, as a forger would in an image editor.
async function forge() {
  if (!state.cert) return;
  const field = $("#fField").value;
  const value = $("#fValue").value.trim() || (field === "graduationYear" ? "2020" : "PhD");
  const c = $("#forgeCanvas");
  const g = c.getContext("2d");
  const img = await loadImage("data:image/png;base64," + state.cert.certificatePng);
  g.drawImage(img, 0, 0);
  const [x, y, w, h] = state.cert.fieldBoxes[field];
  const size = { name: 44, degree: 36, rollNumber: 26, graduationYear: 26 }[field];
  g.font = `bold ${size}px serif`;
  const left = field === "graduationYear" || field === "rollNumber";
  const fw = Math.max(w, g.measureText(value).width + 12);
  g.fillStyle = "#fbf8f0";
  g.fillRect(left ? x : x + w / 2 - fw / 2, y, fw, h);
  g.fillStyle = "#1b2a4a";
  g.textAlign = left ? "left" : "center";
  g.textBaseline = "alphabetic";
  g.fillText(value, left ? x + 6 : x + w / 2, y + h - (size > 30 ? 14 : 10));
  const url = c.toDataURL("image/png");
  state.forged = url;
  $("#pPreview").src = url;
  $("#pPreview").hidden = false;
  $("#fDownload").href = url;
  $("#fDownload").hidden = false;
  $("#fCheck").disabled = false;
  $("#pResult").innerHTML = `<div class="empty"><span class="icon">${ICONS.image}</span>Edited image ready · ${esc(FIELD_LABEL[field])} → ${esc(value)}</div>`;
}

// ---------------------------------------------------------------- own revocation

async function revoke(by) {
  if (!state.cert) return;
  const r = await post("/api/try/revoke", { credentialId: state.cert.credentialId, by });
  const out = $("#rResult");
  if (!r.ok) {
    out.innerHTML = `<div class="msg bad">${esc(r.error)}</div>`;
    return;
  }
  addTime(r.timings);
  bump("revoked");
  out.innerHTML = `<div class="badges"><span class="pill good">&#10003; ${by === "holder" ? "Reported lost" : "Revoked by college"} on-chain</span>
    <span class="pill">${r.revocations} revocation entr${r.revocations === 1 ? "y" : "ies"}</span></div>`;
}

// ---------------------------------------------------------------- results

function renderResults() {
  $("#resultsBody").innerHTML = RESULTS.map((row) => {
    const r = state.results[row.key];
    const badge = !r ? '<span class="badge wait">PENDING</span>'
      : `<span class="badge ${r.ok ? "ok" : "bad"}">${r.ok ? "PASS" : "FAIL"}</span>`;
    return `<tr><td><b>${esc(row.label)}</b></td><td class="res">${badge} ${r ? esc(r.text) : ""}</td>
      <td><a href="#${row.page + 1}" data-go="${row.page}">Open &rarr;</a></td></tr>`;
  }).join("");
}

// ---------------------------------------------------------------- wiring

function loadLogo() {
  const img = $("#logo");
  const tries = ["logo.png", "logo.jpg", "logo.svg"];
  const tryNext = () => {
    if (!tries.length) return;
    img.onload = () => $("#logoSlot").classList.add("has-logo");
    img.onerror = tryNext;
    img.src = tries.shift();
  };
  tryNext();
}

async function start() {
  $$("[data-icon]").forEach((el) => {
    if (!el.classList.contains("page")) el.innerHTML = ICONS[el.dataset.icon] || "";
  });
  buildNav();
  loadLogo();
  await post("/api/ppssi/reset");
  await post("/api/try/reset");
  $("#prev").onclick = () => go(state.page - 1);
  $("#next").onclick = () => go(state.page + 1);
  $$("[data-run]").forEach((b) => (b.onclick = () => runUpTo(+b.dataset.run, b)));
  $("#tIssue").onclick = issue;
  $("#tVerify").onclick = verify;
  $("#pOriginal").onclick = () => state.cert && checkPhoto("data:image/png;base64," + state.cert.certificatePng);
  $("#pFile").onchange = async (e) => {
    const f = e.target.files[0];
    if (f) checkPhoto(await fileToDataUrl(f));
    e.target.value = "";
  };
  $("#fApply").onclick = forge;
  $("#fCheck").onclick = () => state.forged && checkPhoto(state.forged);
  $("#rIssuer").onclick = () => revoke("issuer");
  $("#rHolder").onclick = () => revoke("holder");
  $("#rCheck").onclick = () => state.cert && checkPhoto("data:image/png;base64," + state.cert.certificatePng, "#rResult");
  document.addEventListener("click", (e) => {
    const a = e.target.closest("[data-go]");
    if (a) {
      e.preventDefault();
      go(+a.dataset.go);
    }
  });
  document.addEventListener("keydown", (e) => {
    if (e.target.closest("input, select, textarea")) return;
    if (e.key === "ArrowRight") go(state.page + 1);
    if (e.key === "ArrowLeft") go(state.page - 1);
  });
  renderKpis();
  renderResults();
  const fromHash = parseInt(location.hash.slice(1), 10);
  go(Number.isFinite(fromHash) ? fromHash - 1 : 0);
}

start();
