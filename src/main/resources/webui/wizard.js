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
  sigma: P('<path d="M17 5H6l6.5 7L6 19h11"/>'),
  plus: P('<rect x="3" y="3" width="18" height="18" rx="4"/><path d="M12 8v8M8 12h8"/>'),
  office: P('<path d="M4 21V5a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v16M16 9h2a2 2 0 0 1 2 2v10M2 21h20M8 7h4M8 11h4M8 15h4"/>'),
  wallet: P('<rect x="3" y="6" width="18" height="14" rx="2"/><path d="M3 10h18M16 15h2M6 6l9-3 2 3"/>'),
  search: P('<circle cx="11" cy="11" r="6.5"/><path d="M20 20l-4.2-4.2M8.5 11l2 2 3.5-3.5"/>'),
  chain: P('<rect x="2" y="9" width="6" height="6" rx="1.2"/><rect x="9" y="9" width="6" height="6" rx="1.2"/><rect x="16" y="9" width="6" height="6" rx="1.2"/><path d="M8 12h1M15 12h1"/>'),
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
  9: "Issuer without accreditation",
  10: "Issuer revokes a wrong certificate",
  11: "Holder reports a lost certificate",
  12: "Re-issued certificate accepted",
};

const $ = (sel, el = document) => el.querySelector(sel);
const $$ = (sel, el = document) => [...el.querySelectorAll(sel)];
const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));

const state = { page: 0, nextStep: 1 };

async function post(path, body) {
  try {
    const res = await fetch(path, { method: "POST", headers: { "Content-Type": "application/json" },
      body: body ? JSON.stringify(body) : "" });
    return await res.json();
  } catch (e) {
    return { ok: false, error: "Server not reachable: " + e.message };
  }
}

// ---------------------------------------------------------------- navigation

const pages = $$(".page");

/** The Source code page counts only while the code view is on (see code.js). */
const pageCount = () => pages.length - (document.body.classList.contains("code-on") ? 0 : pages.filter((p) => "codePage" in p.dataset).length);

function buildNav() {
  $("#stepper").innerHTML = pages.map((p, i) =>
    (i === 0 || pages[i - 1].dataset.group !== p.dataset.group ? `<div class="nav-group">${esc(p.dataset.group || "")}</div>` : "") +
    `<button class="nav-item${"codePage" in p.dataset ? " code-only" : ""}" data-page="${i}"><span class="ni">${ICONS[p.dataset.icon] || ""}</span>
      <span>${esc(p.dataset.title)}</span><span class="nn">${i + 1}</span></button>`).join("");
  $("#stepper").addEventListener("click", (e) => {
    const b = e.target.closest(".nav-item");
    if (b) go(+b.dataset.page);
  });
}

function position() {
  $("#prev").disabled = state.page === 0;
  $("#next").hidden = state.page === pageCount() - 1;
  // on the portal pages the numbered steps lead the way, so these two only turn the pages
  const portal = pages[state.page].dataset.group === "Portals";
  $("#next").innerHTML = portal ? "Next page &rarr;" : "Next &rarr;";
  $("#next").className = portal ? "ghost" : "primary";
  $("#crumb").textContent = `${pages[state.page].dataset.group || ""} · ${state.page + 1} of ${pageCount()}`;
}

function go(i) {
  state.page = Math.max(0, Math.min(pageCount() - 1, i));
  pages.forEach((p, k) => (p.hidden = k !== state.page));
  $$(".nav-item").forEach((d, k) => d.classList.toggle("active", k === state.page));
  position();
  $("#pageTitle").textContent = pages[state.page].dataset.title;
  window.scrollTo({ top: 0 });
  history.replaceState(null, "", `#${state.page + 1}`);
  document.dispatchEvent(new CustomEvent("ppssi:page", { detail: pages[state.page] }));
}

window.ppssiPosition = position;
window.ppssiGo = (el) => go(pages.indexOf(el));
window.ppssiGoId = (id) => go(pages.indexOf(document.getElementById(id)));

// ---------------------------------------------------------------- automated attack tests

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
    <span><span class="name">${esc(c.name)}</span> <span class="d">${esc(c.detail)}</span>
    ${c.line ? `<button class="src code-only" data-src="Verifier.java:${c.line}" title="Show the line that decided this">Verifier.java:${c.line}</button>` : ""}</span></li>`).join("")}</ul>`;
}
window.ppssiChecks = checksHtml;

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
    await new Promise((res) => setTimeout(res, 120));
  }
  if (button) button.textContent = "Completed";
}

// ---------------------------------------------------------------- start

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

function start() {
  $$("[data-icon]").forEach((el) => {
    if (!el.classList.contains("page")) el.innerHTML = ICONS[el.dataset.icon] || "";
  });
  buildNav();
  loadLogo();
  post("/api/ppssi/reset");
  $("#prev").onclick = () => go(state.page - 1);
  $("#next").onclick = () => go(state.page + 1);
  $$("[data-run]").forEach((b) => (b.onclick = () => runUpTo(+b.dataset.run, b)));
  document.addEventListener("click", (e) => {
    const a = e.target.closest("[data-go]");
    if (a) {
      e.preventDefault();
      go(+a.dataset.go);
    }
  });
  document.addEventListener("keydown", (e) => {
    if (e.target.closest("input, select, textarea, .listing")) return;
    if (e.key === "ArrowRight") go(state.page + 1);
    if (e.key === "ArrowLeft") go(state.page - 1);
  });
  const fromHash = parseInt(location.hash.slice(1), 10);
  go(Number.isFinite(fromHash) ? fromHash - 1 : 0);
}

start();
