// PPSSI-CDA demo: ten pages, one after another. Plain JavaScript: it only calls the Java
// server (src/main/java/webui) and shows its answers.
"use strict";

const ICONS = {
  college: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 3 1 8.5 12 14l9-4.5V16h2V8.5L12 3z"/><path d="M5 12.2V16c0 1.9 3.1 3.5 7 3.5s7-1.6 7-3.5v-3.8l-7 3.5-7-3.5z"/></svg>',
  student: '<svg viewBox="0 0 24 24" fill="currentColor"><circle cx="12" cy="7.5" r="4"/><path d="M4 21c0-4.4 3.6-7.5 8-7.5s8 3.1 8 7.5H4z"/></svg>',
  bank: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 2 2 7v2h20V7L12 2z"/><path d="M4 10h3v8H4zm6.5 0h3v8h-3zM17 10h3v8h-3zM2 19h20v3H2z"/></svg>',
};

const STEP_TITLES = {
  1: "Consortium admits the domains; each publishes its parameters",
  2: "College, bank and hospital register their DIDs; trust rule set",
  3: "College issues Asha's degree",
  4: "Bank checks the degree, seeing only what it asked for",
  5: "Asha visits the bank again: can the visits be linked?",
  6: "Cross-domain trust rules: a health certificate the bank does not trust",
  7: "Attack: an old proof is sent again, or forwarded to another bank",
  8: "Attack: the degree is changed to PhD",
  9: "Attack: a fake university issues a degree",
  10: "College cancels a wrongly issued certificate",
  11: "Student reports a lost certificate",
  12: "College re-issues the degree; it works again",
};

const FIELD_LABEL = { name: "Student name", rollNumber: "Roll number", degree: "Degree", graduationYear: "Graduation year",
  issuer: "Issuer", expirationDate: "Expiry date", "picture size": "Picture size" };

// Results table: feature -> where it is shown and how it is judged.
const RESULTS = [
  { key: "setup", label: "Domains, DIDs and trust rules published on the ledger", page: 2 },
  { key: "issue", label: "College issues a signed W3C Verifiable Credential", page: 3 },
  { key: "verify", label: "Bank in another domain accepts it (cross-domain)", page: 5 },
  { key: "disclose", label: "Bank sees only the fields the student chose", page: 5 },
  { key: "photoValid", label: "Genuine certificate picture is VALID", page: 6 },
  { key: "photoTamper", label: "Edited certificate picture is TAMPERED (area boxed)", page: 6 },
  { key: "photoFake", label: "Unsigned picture or fake university is rejected", page: 6 },
  { key: "s5", label: "Visits cannot be linked (new pseudonym each time)", page: 7 },
  { key: "s6", label: "Each domain decides which domains it trusts", page: 7 },
  { key: "s7", label: "Replayed or forwarded proofs are rejected", page: 8 },
  { key: "s8", label: "Altered certificate is rejected", page: 8 },
  { key: "s9", label: "Fake (unaccredited) university is rejected", page: 8 },
  { key: "s10", label: "College can cancel a wrong certificate", page: 9 },
  { key: "s11", label: "Student can cancel a lost certificate", page: 9 },
  { key: "s12", label: "Re-issued certificate works", page: 9 },
];

const $ = (sel, el = document) => el.querySelector(sel);
const $$ = (sel, el = document) => [...el.querySelectorAll(sel)];
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));

const state = {
  page: 0,
  nextStep: 1,
  busy: false,
  cert: null, // last issue response
  results: {}, // key -> { ok, text }
  totalMs: 0,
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

// ---------------------------------------------------------------- pages

const pages = $$(".page");

function buildStepper() {
  $("#stepper").innerHTML = pages.map((p, i) =>
    `<button class="dot" data-page="${i}"><span class="n">${i + 1}</span><span class="t">${esc(p.dataset.title)}</span></button>`).join("");
  $("#stepper").addEventListener("click", (e) => {
    const b = e.target.closest(".dot");
    if (b) go(+b.dataset.page);
  });
}

function go(i) {
  state.page = Math.max(0, Math.min(pages.length - 1, i));
  pages.forEach((p, k) => (p.hidden = k !== state.page));
  $$(".dot").forEach((d, k) => {
    d.classList.toggle("active", k === state.page);
    d.classList.toggle("seen", k < state.page);
  });
  $("#prev").disabled = state.page === 0;
  $("#next").disabled = state.page === pages.length - 1;
  $("#next").innerHTML = state.page === pages.length - 2 ? "See results &rarr;" : "Next &rarr;";
  $("#pageNo").textContent = `Page ${state.page + 1} of ${pages.length}`;
  refreshCertBlocks();
  window.scrollTo({ top: 0 });
  history.replaceState(null, "", `#${state.page + 1}`);
}

function refreshCertBlocks() {
  const has = !!state.cert;
  $$(".need-cert").forEach((e) => (e.hidden = has));
  $$(".has-cert").forEach((e) => (e.hidden = !has));
}

// ---------------------------------------------------------------- scenario steps (pages 2, 7, 8, 9)

function stepCard(n) {
  let card = $(`#step-${n}`);
  if (!card) {
    const holder = $$(".step-cards").find((h) => h.dataset.steps.split(",").includes(String(n)));
    card = document.createElement("div");
    card.id = `step-${n}`;
    card.className = "card";
    holder.appendChild(card);
  }
  return card;
}

function renderStep(n, r) {
  const card = stepCard(n);
  if (!r.ok) {
    card.className = "card done error";
    card.innerHTML = `<h3>Step ${n}. ${esc(STEP_TITLES[n])}</h3><div class="err">${esc(r.error)}</div>`;
    return;
  }
  const a = r.assessment;
  let html = `<div class="head-line"><b class="st">Step ${n}. ${esc(STEP_TITLES[n])}</b>
    <span class="verdict a-${a}">${esc(r.verdict)}</span><span class="ms">${r.totalMs.toFixed(1)} ms</span></div>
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
  card.className = `card done a-${a}`;
  card.innerHTML = html;
}

// Steps run strictly in order; a second click waits for the running steps to finish.
let chain = Promise.resolve();
function runUpTo(last, button) {
  if (button) button.disabled = true;
  chain = chain.then(() => runSteps(last, button));
  return chain;
}

async function runSteps(last, button) {
  state.busy = true;
  if (state.nextStep === 1) await post("/api/ppssi/reset");
  while (state.nextStep <= last) {
    const n = state.nextStep;
    const card = stepCard(n);
    card.className = "card running";
    card.innerHTML = `<b class="st">Step ${n}. ${esc(STEP_TITLES[n])}</b><div class="waiting">Running the real code...</div>`;
    const r = await post(`/api/ppssi/step/${n}`, { disclose: ["degree", "graduationYear"] });
    renderStep(n, r);
    if (!r.ok) break;
    state.nextStep++;
    state.totalMs += r.totalMs;
    if (n === 2) record("setup", true, "3 domains, DIDs registered, finance trusts education");
    if (n >= 5) record(`s${n}`, r.assessment === "ok", `${r.verdict}: ${r.summary}`);
    await new Promise((res) => setTimeout(res, 250));
  }
  state.busy = false;
  if (button) button.textContent = "Done";
}

// ---------------------------------------------------------------- page 3: issue

async function issue() {
  const msg = $("#tIssueMsg");
  msg.className = "try-msg";
  msg.textContent = "Signing with the real code...";
  $("#tIssue").disabled = true;
  const r = await post("/api/try/issue", {
    issuer: $("#tIssuer").value,
    claims: { name: $("#tName").value, rollNumber: $("#tRoll").value, degree: $("#tDegree").value,
      graduationYear: $("#tYear").value },
  });
  $("#tIssue").disabled = false;
  if (!r.ok) {
    msg.className = "try-msg bad";
    msg.textContent = r.error;
    return;
  }
  state.cert = r;
  addTime(r.timings);
  msg.innerHTML = r.timings.map((t) => `${esc(t.what)}: ${t.ms} ms`).join("<br>");
  const src = "data:image/png;base64," + r.certificatePng;
  $("#certEmpty").hidden = true;
  $("#certBody").hidden = false;
  $("#certImg").src = src;
  $("#certDownload").href = src;
  $("#tIssuedLine").innerHTML = `<span class="pill good">Signed</span><span class="pill good">UserVerify: TRUE</span>
    by <b>${esc(r.issuerName)}</b> (${esc(r.issuer)}) ` +
    (r.accredited ? '<span class="pill good">accredited</span>' : '<span class="pill warn">NOT accredited</span>');
  // wallet page
  $("#walletVc").textContent = r.credential;
  $$("#shareList em").forEach((e) => (e.textContent = r.claims[e.dataset.v] || ""));
  $("#tResult").innerHTML = "";
  $("#pOriginal").disabled = false;
  $("#fApply").disabled = false;
  $("#fCheck").disabled = true;
  $("#fDownload").hidden = true;
  $("#rResult").innerHTML = "";
  if (r.accredited) record("issue", true, `Issued to ${r.claims.name} by ${r.issuerName}; wallet UserVerify TRUE`);
  refreshCertBlocks();
}

// ---------------------------------------------------------------- page 5: verify

function checksHtml(checks) {
  return `<ul class="checks">${checks.map((c) => `<li><span class="${c.ok ? "ok" : "bad"}">${c.ok ? "&#10003;" : "&#10007;"}</span>
    <span class="name">${esc(c.name)}</span>: ${esc(c.detail)}</li>`).join("")}</ul>`;
}

function banner(r, who) {
  return `<div class="banner ${r.accepted ? "valid" : "invalid"}">
    <div class="big">${r.accepted ? "&#10003; " : "&#10007; "}${esc(r.headline)}</div>
    <div class="why">${r.accepted ? `Accepted by ${who}` : `Rejected by ${who}`}. ${esc(r.reason)}</div></div>`;
}

async function verify() {
  if (!state.cert) return;
  const out = $("#tResult");
  out.innerHTML = '<div class="try-msg">The bank is checking with the real verifier...</div>';
  const disclose = $$("#shareList input:checked").map((i) => i.value);
  const r = await post("/api/try/verify", { credentialId: state.cert.credentialId, credential: state.cert.credential, disclose });
  if (!r.ok) {
    out.innerHTML = `<div class="try-msg bad">${esc(r.error)}</div>`;
    return;
  }
  addTime(r.timings);
  const seen = Object.entries(r.sees).map(([k, v]) => `<span class="chip seen">${esc(FIELD_LABEL[k] || k)}: ${esc(v)}</span>`).join("") ||
    "<span class='chip hidden'>only that it is a valid degree</span>";
  const hid = r.hidden.map((k) => `<span class="chip hidden">${esc(FIELD_LABEL[k] || k)}</span>`).join("") || "<span class='chip hidden'>nothing</span>";
  out.innerHTML = banner(r, "SBI bank (finance domain)") +
    `<div class="two"><div class="panel"><div class="sees"><div><h4>Bank sees</h4>${seen}</div><div><h4>Hidden from bank</h4>${hid}</div></div>
     <div class="timings">${r.timings.map((t) => `${esc(t.what)}: ${t.ms} ms`).join(" &middot; ")}</div>
     <details><summary>What the wallet sent (W3C Verifiable Presentation)</summary><pre>${esc(r.presentation)}</pre></details></div>
     <div class="panel"><h3>Bank's checks</h3>${checksHtml(r.checks)}</div></div>`;
  record("verify", r.accepted, `${r.headline}: ${r.reason}`);
  if (r.accepted) record("disclose", true, `Saw ${Object.keys(r.sees).map((k) => FIELD_LABEL[k]).join(", ") || "nothing"}; hidden: ${r.hidden.map((k) => FIELD_LABEL[k]).join(", ") || "nothing"}`);
}

// ---------------------------------------------------------------- page 6: photo check

async function checkPhoto(dataUrl, label, target = "#pResult") {
  const out = $(target);
  if (target === "#pResult") {
    $("#pPreview").src = dataUrl;
    $("#pPreview").hidden = false;
  }
  out.innerHTML = '<div class="try-msg">Reading the security strip and checking...</div>';
  const r = await post("/api/try/photo", { image: dataUrl });
  if (!r.ok) {
    out.innerHTML = `<div class="try-msg bad">${esc(r.error)}</div>`;
    return r;
  }
  addTime(r.timings);
  let html = banner(r, "SBI bank") + `<p class="hint">Checked: ${esc(label)}</p>`;
  html += `<img class="cert marked" src="data:image/png;base64,${r.markedPng}" alt="Checked picture">`;
  if (r.changes.length) {
    html += `<div class="res-block"><h4>Changed after signing</h4><ul class="changes">${r.changes.map((c) =>
      `<li class="sent">${c.fields.length ? c.fields.map((f) => esc(FIELD_LABEL[f] || f)).join(", ") : "an area of the picture"}
       (x ${c.box[0]}, y ${c.box[1]}, ${c.box[2]} x ${c.box[3]} px)</li>`).join("")}</ul></div>`;
  }
  if (Object.keys(r.sees).length) {
    html += `<div class="res-block"><h4>Values the college signed</h4>${Object.entries(r.sees).map(([k, v]) =>
      `<span class="chip seen">${esc(FIELD_LABEL[k] || k)}: ${esc(v)}</span>`).join("")}</div>`;
  }
  html += `<div class="res-block"><h4>Checks</h4>${checksHtml(r.checks)}</div>`;
  html += `<div class="timings">${r.timings.map((t) => `${esc(t.what)}: ${t.ms} ms`).join(" &middot; ")}</div>`;
  out.innerHTML = html;
  if (r.headline === "VALID") record("photoValid", true, "VALID: signature, trust, revocation and every pixel match");
  if (r.headline === "TAMPERED") record("photoTamper", true, `TAMPERED: ${r.changes.map((c) => c.fields.map((f) => FIELD_LABEL[f] || f).join(", ") || "area").join("; ")} boxed in red`);
  if (r.headline === "FAKE" || r.headline === "UNTRUSTED ISSUER") record("photoFake", true, `${r.headline}: ${r.reason}`);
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

// Paints a new value over one field of the issued picture, like a forger in an image editor.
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
  const tw = g.measureText(value).width + 12;
  const fw = Math.max(w, tw);
  const fx = left ? x : x + w / 2 - fw / 2;
  g.fillStyle = "#fbf8f0";
  g.fillRect(fx, y, fw, h);
  g.fillStyle = "#1b2a4a";
  g.textAlign = left ? "left" : "center";
  g.textBaseline = "alphabetic";
  g.fillText(value, left ? x + 6 : x + w / 2, y + h - (size > 30 ? 14 : 10));
  const url = c.toDataURL("image/png");
  state.forged = { url, label: `forged copy (${FIELD_LABEL[field].toLowerCase()} changed to "${value}")` };
  $("#pPreview").src = url;
  $("#pPreview").hidden = false;
  $("#fDownload").href = url;
  $("#fDownload").hidden = false;
  $("#fCheck").disabled = false;
  $("#pResult").innerHTML = `<div class="empty">Forged copy ready: ${esc(FIELD_LABEL[field].toLowerCase())} now says "${esc(value)}". Press "Check the forged copy".</div>`;
}

// ---------------------------------------------------------------- page 9: cancel own certificate

async function revoke(by) {
  if (!state.cert) return;
  const r = await post("/api/try/revoke", { credentialId: state.cert.credentialId, by });
  const out = $("#rResult");
  if (!r.ok) {
    out.innerHTML = `<div class="try-msg bad">${esc(r.error)}</div>`;
    return;
  }
  addTime(r.timings);
  out.innerHTML = `<div class="try-msg">&#10003; ${esc(r.message)} Revocation entries for this college: ${r.revocations}. Now check the picture again.</div>`;
}

// ---------------------------------------------------------------- page 10: results

function renderResults() {
  $("#resultsBody").innerHTML = RESULTS.map((row) => {
    const r = state.results[row.key];
    const cell = !r ? '<td class="pending">not run yet</td>'
      : `<td class="${r.ok ? "yes" : "no"}">${r.ok ? "&#10003;" : "&#10007;"} ${esc(r.text)}</td>`;
    return `<tr><td>${esc(row.label)}</td><td><a href="#${row.page}" data-go="${row.page - 1}">${row.page}</a></td>${cell}</tr>`;
  }).join("");
  const done = RESULTS.filter((r) => state.results[r.key]).length;
  const ok = RESULTS.filter((r) => state.results[r.key] && state.results[r.key].ok).length;
  $("#totals").textContent = `${ok} of ${RESULTS.length} shown working (${done} run). Time spent in the real code: ${state.totalMs.toFixed(1)} ms.`;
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
  $$("[data-icon]").forEach((el) => (el.innerHTML = ICONS[el.dataset.icon]));
  buildStepper();
  loadLogo();
  await post("/api/ppssi/reset");
  await post("/api/try/reset");
  $("#prev").onclick = () => go(state.page - 1);
  $("#next").onclick = () => go(state.page + 1);
  $$("[data-run]").forEach((b) => (b.onclick = () => runUpTo(+b.dataset.run, b)));
  $("#tIssue").onclick = issue;
  $("#tVerify").onclick = verify;
  $("#pOriginal").onclick = () => state.cert && checkPhoto("data:image/png;base64," + state.cert.certificatePng, "the certificate as issued");
  $("#pFile").onchange = async (e) => {
    const f = e.target.files[0];
    if (f) checkPhoto(await fileToDataUrl(f), `uploaded file "${f.name}"`);
    e.target.value = "";
  };
  $("#fApply").onclick = forge;
  $("#fCheck").onclick = () => state.forged && checkPhoto(state.forged.url, state.forged.label);
  $("#rIssuer").onclick = () => revoke("issuer");
  $("#rHolder").onclick = () => revoke("holder");
  $("#rCheck").onclick = () => state.cert && checkPhoto("data:image/png;base64," + state.cert.certificatePng,
    "the certificate as issued, after cancelling it", "#rResult");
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
  renderResults();
  const fromHash = parseInt(location.hash.slice(1), 10);
  go(Number.isFinite(fromHash) ? fromHash - 1 : 0);
}

start();
