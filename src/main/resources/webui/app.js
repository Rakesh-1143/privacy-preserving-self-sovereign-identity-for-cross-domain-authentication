// PPSSI-CDA demo page. Plain JavaScript: it only calls the Java server and shows its answers.
"use strict";

const ICONS = {
  // graduation cap: the college that issues the degree
  college: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 3 1 8.5 12 14l9-4.5V16h2V8.5L12 3z"/><path d="M5 12.2V16c0 1.9 3.1 3.5 7 3.5s7-1.6 7-3.5v-3.8l-7 3.5-7-3.5z"/></svg>',
  // person: the student holding the wallet
  student: '<svg viewBox="0 0 24 24" fill="currentColor"><circle cx="12" cy="7.5" r="4"/><path d="M4 21c0-4.4 3.6-7.5 8-7.5s8 3.1 8 7.5H4z"/></svg>',
  // bank building: the verifier
  bank: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 2 2 7v2h20V7L12 2z"/><path d="M4 10h3v8H4zm6.5 0h3v8h-3zM17 10h3v8h-3zM2 19h20v3H2z"/></svg>',
};

// One row per step. "who" = roles that take part (used for the icons and the role highlight).
const STEPS = [
  { title: "Set up the system", who: [] },
  { title: "Register organisations and keys", who: ["college", "bank"] },
  { title: "College issues the degree certificate", who: ["college", "student"] },
  { title: "Bank checks the degree, seeing only what it asked for", who: ["student", "bank"] },
  { title: "Student visits the bank again (can the visits be linked?)", who: ["student", "bank"] },
  { title: "Cross-domain check: a bank outside the college's system", who: ["student", "bank"] },
  { title: "Attack: an old proof is sent again or forwarded", who: ["bank"] },
  { title: "Attack: the degree is changed to PhD", who: ["student", "bank"] },
  { title: "Attack: a fake university issues a degree", who: ["college", "bank"] },
  { title: "College cancels a wrongly issued certificate", who: ["college", "bank"] },
  { title: "Student reports a lost certificate", who: ["student", "bank"] },
  { title: "College re-issues the degree", who: ["college", "student"] },
];

// Rows of the summary table: which step proves which property.
const SUMMARY = [
  { step: 4, label: "Selective disclosure (bank sees only what it asked for)" },
  { step: 5, label: "Visits cannot be linked (new pseudonym each time)" },
  { step: 6, label: "Works across domains (education to finance)" },
  { step: 7, label: "Stops replayed or forwarded proofs" },
  { step: 8, label: "Detects altered certificates" },
  { step: 9, label: "Blocks fake (unaccredited) issuers" },
  { step: 10, label: "Issuer can cancel a wrong certificate" },
  { step: 11, label: "Holder can cancel a lost certificate" },
  { step: 12, label: "Old copy stops working after re-issue" },
];

const SIDES = ["disims", "ppssi"];
const TAG = { ok: "Safe", weak: "Weakness", limit: "Limitation", info: "Setup" };
const next = { disims: 1, ppssi: 1 };
const totals = { disims: 0, ppssi: 0 };
const results = { disims: {}, ppssi: {} };
let busy = false;

const $ = (sel, el = document) => el.querySelector(sel);
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function icon(name, cls = "") {
  return `<span class="icon ${cls}">${ICONS[name]}</span>`;
}

function disclosed() {
  return [...document.querySelectorAll(".disclose input:checked")].map((i) => i.value);
}

function buildPage() {
  document.querySelectorAll("[data-icon]").forEach((el) => (el.innerHTML = ICONS[el.dataset.icon]));
  const flow = $("#flow");
  flow.innerHTML = "";
  STEPS.forEach((s, i) => {
    const n = i + 1;
    const who = s.who.length ? s.who.map((w) => icon(w, "sm")).join('<span class="arr">&rarr;</span>') : "";
    const row = document.createElement("div");
    row.className = "row";
    row.id = `row-${n}`;
    row.innerHTML = `
      <div class="row-title"><h3>Step ${n}. ${esc(s.title)}</h3><span class="who">${who}</span>
        <button class="small row-run" data-step="${n}">Run on both</button></div>
      <div class="card" id="disims-${n}"></div>
      <div class="gutter"><div class="num">${n}</div></div>
      <div class="card" id="ppssi-${n}"></div>`;
    flow.appendChild(row);
  });
  flow.addEventListener("click", (e) => {
    const b = e.target.closest("button");
    if (!b || busy) return;
    if (b.dataset.side) runOne(b.dataset.side, +b.dataset.step);
    else if (b.dataset.step) runRow(+b.dataset.step);
  });
  $("#btnNext").onclick = () => !busy && runRow(Math.min(next.disims, next.ppssi));
  $("#btnAll").onclick = runAll;
  $("#btnReset").onclick = reset;
  loadLogo();
}

// The college logo: put logo.png (or .jpg / .svg) next to pom.xml and reload the page.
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

function renderAll() {
  for (let n = 1; n <= STEPS.length; n++) {
    for (const side of SIDES) {
      if (!results[side][n]) renderWaiting(side, n);
    }
    const row = $(`#row-${n}`);
    row.classList.toggle("done", !!(results.disims[n] && results.ppssi[n]));
    row.querySelector(".row-run").disabled = busy || n !== Math.min(next.disims, next.ppssi) ||
      (results.disims[n] && results.ppssi[n]);
  }
  $("#totalDisims").textContent = `Total time: ${totals.disims.toFixed(1)} ms`;
  $("#totalPpssi").textContent = `Total time: ${totals.ppssi.toFixed(1)} ms`;
  $("#btnNext").disabled = busy || Math.min(next.disims, next.ppssi) > STEPS.length;
  $("#btnAll").disabled = busy || Math.min(next.disims, next.ppssi) > STEPS.length;
  $("#btnReset").disabled = busy;
  renderSummary();
}

function renderWaiting(side, n) {
  const card = $(`#${side}-${n}`);
  const ready = next[side] === n;
  card.className = "card" + (ready ? " ready" : "");
  card.innerHTML = `<div class="waiting"><span>${ready ? "Ready to run" : "Waiting for step " + next[side]}</span>
    <button class="small" data-side="${side}" data-step="${n}" ${ready && !busy ? "" : "disabled"}>Run</button></div>`;
}

function renderResult(side, n, r) {
  const card = $(`#${side}-${n}`);
  if (!r.ok) {
    card.className = "card done error";
    card.innerHTML = `<div class="err">${esc(r.error)}</div>`;
    return;
  }
  const a = r.assessment;
  card.className = `card done a-${a}`;
  let html = `<div class="head-line"><span class="verdict a-${a}">${esc(r.verdict)}</span>
    <span class="tag a-${a}">${TAG[a] || ""}</span><span class="ms">${r.totalMs.toFixed(1)} ms</span></div>
    <div class="summary-line">${esc(r.summary)}</div>`;
  if (r.sees) {
    const seen = Object.entries(r.sees).map(([k, v]) => `<span class="chip seen">${esc(k)}: ${esc(v)}</span>`).join("");
    const hid = r.hidden.map((k) => `<span class="chip hidden">${esc(k)}</span>`).join("") || "<span class='chip hidden'>nothing</span>";
    html += `<div class="sees"><div><h4>Bank sees</h4>${seen}</div><div><h4>Hidden from bank</h4>${hid}</div></div>`;
  }
  if (r.lines.length) html += `<ul class="lines">${r.lines.map((l) => `<li>${esc(l)}</li>`).join("")}</ul>`;
  if (r.checks.length) {
    html += `<ul class="checks">${r.checks.map((c) => `<li><span class="${c.ok ? "ok" : "bad"}">${c.ok ? "&#10003;" : "&#10007;"}</span>
      <span class="name">${esc(c.name)}</span>: ${esc(c.detail)}</li>`).join("")}</ul>`;
  }
  if (r.timings.length) html += `<div class="timings">${r.timings.map((t) => `${esc(t.what)}: ${t.ms} ms`).join(" &middot; ")}</div>`;
  if (r.json) html += `<details><summary>${esc(r.jsonLabel)}</summary><pre>${esc(r.json)}</pre></details>`;
  card.innerHTML = html;
}

function renderSummary() {
  const cell = (side, step) => {
    const r = results[side][step];
    if (!r) return '<td class="pending">not run yet</td>';
    if (!r.ok) return '<td class="no">error</td>';
    if (r.assessment === "ok") {
      const note = side === "disims" && step === 4 ? "Yes, inside one system only" : "Yes";
      return `<td class="${note === "Yes" ? "yes" : "part"}">&#10003; ${note}</td>`;
    }
    return `<td class="no">&#10007; No (${esc(r.verdict)})</td>`;
  };
  $("#summaryBody").innerHTML = SUMMARY.map((s) =>
    `<tr><td>${esc(s.label)}</td>${cell("disims", s.step)}${cell("ppssi", s.step)}</tr>`).join("");
}

function highlightRoles(n, on) {
  document.querySelectorAll(".role").forEach((el) =>
    el.classList.toggle("active", on && STEPS[n - 1].who.includes(el.dataset.role)));
  $(`#row-${n}`).classList.toggle("active", on);
}

async function call(path, body) {
  const res = await fetch(path, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: body ? JSON.stringify(body) : "",
  });
  return res.json();
}

async function runOne(side, n) {
  if (next[side] !== n) return;
  busy = true;
  renderAll();
  highlightRoles(n, true);
  const card = $(`#${side}-${n}`);
  card.className = "card running";
  card.innerHTML = '<div class="waiting">Running the real code...</div>';
  let r;
  try {
    r = await call(`/api/${side}/step/${n}`, { disclose: disclosed() });
  } catch (e) {
    r = { ok: false, error: "Server not reachable: " + e.message };
  }
  results[side][n] = r;
  if (r.ok) {
    next[side] = n + 1;
    totals[side] += r.totalMs;
  }
  renderResult(side, n, r);
  highlightRoles(n, false);
  busy = false;
  renderAll();
  return r.ok;
}

async function runRow(n) {
  if (n > STEPS.length) return;
  for (const side of SIDES) {
    if (next[side] === n && !(await runOne(side, n))) return false;
  }
  $(`#row-${n}`).scrollIntoView({ behavior: "smooth", block: "nearest" });
  return true;
}

async function runAll() {
  if (busy) return;
  while (Math.min(next.disims, next.ppssi) <= STEPS.length) {
    if (!(await runRow(Math.min(next.disims, next.ppssi)))) break;
    await sleep(450); // lets each step light up in turn
  }
}

async function reset() {
  if (busy) return;
  await call("/api/reset");
  for (const side of SIDES) {
    next[side] = 1;
    totals[side] = 0;
    results[side] = {};
  }
  window.scrollTo({ top: 0, behavior: "smooth" });
  renderAll();
}

buildPage();
reset(); // the page always starts from step 1, even after a reload

// ---------------- Try it yourself ----------------
// The visitor types the details; the server signs, keeps the credential in a wallet and lets
// the bank verify it with the real PPSSI-CDA code. Edits to the certificate text are sent too.
const tryState = { id: null, original: "", busy: false };
const FIELD_LABEL = { name: "name", rollNumber: "roll number", degree: "degree", graduationYear: "graduation year",
  issuer: "issuer", expirationDate: "expiry date" };

// The server's JSON comes back in any key order; show it in the usual W3C order.
const KEY_ORDER = ["@context", "id", "type", "issuer", "issuanceDate", "expirationDate", "credentialSubject",
  "name", "rollNumber", "degree", "graduationYear", "credentialStatus", "verifiableCredential", "proof"];
function ordered(x) {
  if (Array.isArray(x)) return x.map(ordered);
  if (x === null || typeof x !== "object") return x;
  const keys = Object.keys(x).sort((a, b) => {
    const ia = KEY_ORDER.indexOf(a), ib = KEY_ORDER.indexOf(b);
    return (ia < 0 ? 99 : ia) - (ib < 0 ? 99 : ib);
  });
  const o = {};
  for (const k of keys) o[k] = ordered(x[k]);
  return o;
}
const pretty = (text) => JSON.stringify(ordered(JSON.parse(text)), null, 2);

function showTab(name) {
  document.querySelectorAll(".tab").forEach((t) => t.classList.toggle("active", t.dataset.tab === name));
  $("#tab-steps").hidden = name !== "steps";
  $("#tab-try").hidden = name !== "try";
}

async function callJson(path, body) {
  try {
    const res = await fetch(path, { method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body) });
    return await res.json();
  } catch (e) {
    return { ok: false, error: "Server not reachable: " + e.message };
  }
}

function trySetBusy(b) {
  tryState.busy = b;
  $("#tIssue").disabled = b;
  $("#tVerify").disabled = b || !tryState.id;
}

function markEdited() {
  $("#tVc").classList.toggle("edited", tryState.id && $("#tVc").value !== tryState.original);
}

async function tryIssue() {
  if (tryState.busy) return;
  const msg = $("#tIssueMsg");
  msg.className = "try-msg";
  msg.textContent = "Signing with the real DisIMS code...";
  trySetBusy(true);
  const r = await callJson("/api/try/issue", {
    issuer: $("#tIssuer").value,
    claims: { name: $("#tName").value, rollNumber: $("#tRoll").value, degree: $("#tDegree").value,
      graduationYear: $("#tYear").value },
  });
  trySetBusy(false);
  if (!r.ok) {
    msg.className = "try-msg bad";
    msg.textContent = r.error;
    return;
  }
  tryState.id = r.credentialId;
  tryState.original = pretty(r.credential);
  msg.textContent = r.timings.map((t) => `${t.what}: ${t.ms} ms`).join(" · ");
  $("#tWalletEmpty").hidden = true;
  $("#tWalletBody").hidden = false;
  $("#tVc").value = tryState.original;
  $("#tIssuedLine").innerHTML =
    `<span class="pill good">UserVerify: TRUE</span>Signed by <b>${esc(r.issuerName)}</b> (${esc(r.issuer)}) ` +
    (r.accredited ? '<span class="pill good">accredited</span>' : '<span class="pill warn">NOT accredited</span>') +
    `<br><small>The DisIMS signature (proofValue, ${r.proofLength} characters) is shortened here. You can edit any value below.</small>`;
  $("#tWalletMsg").textContent = "";
  $("#tResult").innerHTML = "";
  markEdited();
  trySetBusy(false);
}

function tryApply() {
  const msg = $("#tWalletMsg");
  let vc;
  try {
    vc = JSON.parse($("#tVc").value);
  } catch (e) {
    msg.className = "try-msg bad";
    msg.textContent = "The certificate text is not valid JSON. Press Restore original.";
    return;
  }
  const f = $("#tField").value;
  const v = $("#tNewValue").value.trim();
  if (!v) {
    msg.className = "try-msg bad";
    msg.textContent = "Type the new value first.";
    return;
  }
  const old = vc.credentialSubject[f];
  vc.credentialSubject[f] = v;
  $("#tVc").value = JSON.stringify(vc, null, 2);
  msg.className = "try-msg";
  msg.textContent = `Changed ${FIELD_LABEL[f]} from "${old}" to "${v}" in the student's copy. Now send it to the bank.`;
  markEdited();
}

function tryRestore() {
  $("#tVc").value = tryState.original;
  $("#tWalletMsg").textContent = "Back to the certificate exactly as the college signed it.";
  $("#tWalletMsg").className = "try-msg";
  markEdited();
}

async function tryVerify() {
  if (tryState.busy || !tryState.id) return;
  const out = $("#tResult");
  out.innerHTML = '<div class="try-msg">The bank is checking with the real verifier...</div>';
  trySetBusy(true);
  const disclose = [...document.querySelectorAll(".share input:checked")].map((i) => i.value);
  const r = await callJson("/api/try/verify", { credentialId: tryState.id, credential: $("#tVc").value, disclose });
  trySetBusy(false);
  if (!r.ok) {
    out.innerHTML = `<div class="try-msg bad">${esc(r.error)}</div>`;
    return;
  }
  let html = `<div class="banner ${r.accepted ? "valid" : "invalid"}">
    <div class="big">${r.accepted ? "&#10003; " : "&#10007; "}${esc(r.headline)}</div>
    <div class="why">${r.accepted ? "Accepted by SBI bank" : "Rejected by SBI bank"}. ${esc(r.reason)}</div></div>`;
  if (r.changes.length) {
    html += `<div class="res-block"><h4>What you changed after the college signed it</h4><ul class="changes">${r.changes.map((c) =>
      `<li class="${c.sentToBank ? "sent" : "notsent"}">${esc(FIELD_LABEL[c.field] || c.field)}: ${c.from === null ? "(not in original)" : `"${esc(c.from)}"`} &rarr; ${c.to === null ? "(deleted)" : `"${esc(c.to)}"`}
       ${c.sentToBank ? "(sent to the bank)" : "(not shared with the bank)"}</li>`).join("")}</ul></div>`;
  }
  const seen = Object.entries(r.sees).map(([k, v]) => `<span class="chip seen">${esc(FIELD_LABEL[k] || k)}: ${esc(v)}</span>`).join("") ||
    "<span class='chip hidden'>only that it is a valid degree</span>";
  const hid = r.hidden.map((k) => `<span class="chip hidden">${esc(FIELD_LABEL[k] || k)}</span>`).join("") || "<span class='chip hidden'>nothing</span>";
  html += `<div class="sees"><div><h4>Bank ${r.accepted ? "sees" : "received"}</h4>${seen}</div><div><h4>Hidden from bank</h4>${hid}</div></div>`;
  html += `<div class="res-block"><h4>Bank's checks</h4><ul class="checks">${r.checks.map((c) => `<li><span class="${c.ok ? "ok" : "bad"}">${c.ok ? "&#10003;" : "&#10007;"}</span>
      <span class="name">${esc(c.name)}</span>: ${esc(c.detail)}</li>`).join("")}</ul></div>`;
  html += `<div class="timings">${r.timings.map((t) => `${esc(t.what)}: ${t.ms} ms`).join(" &middot; ")}</div>`;
  html += `<details><summary>What the student sent to the bank (W3C Verifiable Presentation)</summary><pre>${esc(pretty(r.presentation))}</pre></details>`;
  out.innerHTML = html;
}

document.querySelectorAll(".tab").forEach((t) => (t.onclick = () => showTab(t.dataset.tab)));
$("#tIssue").onclick = tryIssue;
$("#tApply").onclick = tryApply;
$("#tRestore").onclick = tryRestore;
$("#tVerify").onclick = tryVerify;
$("#tVc").addEventListener("input", markEdited);
