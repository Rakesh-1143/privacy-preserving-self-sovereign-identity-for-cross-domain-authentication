// PPSSI-CDA source code inside the interface.
// It is closed until Alt + C is pressed; Alt + C again closes it. Alt + W and Alt + A open the workflow and the
// algorithms of the page in the same place (panels.js), one at a time. While the code view is on:
//  - a panel beside the page shows the methods behind each button of that page, in the order they run.
//    After an action it follows along and lists the transactions that action really wrote.
//  - "Source code" is a browser for all files, with an index of technologies, techniques and algorithms.
// The text comes from /api/code, which reads the files packed next to the running classes.
"use strict";

(() => {
  const $ = (s, el = document) => el.querySelector(s);
  const $$ = (s, el = document) => [...el.querySelectorAll(s)];
  const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));

  let C = null; // { files, flows }
  const ready = fetch("/api/code").then((r) => r.json()).then((r) => {
    if (!r.files || !r.files.length) throw new Error("no source files on this server");
    C = r;
    C.byName = Object.fromEntries(C.files.map((f) => [f.name, f]));
    return C;
  });
  ready.catch(() => {});

  // ---------------------------------------------------------------- lookups

  const className = (f) => f.name.replace(/\.\w+$/, "");
  const fileOf = (cls) => C.byName[cls + ".java"] || C.byName[cls + ".sol"] || C.byName[cls];
  const longest = (list) => list.reduce((a, b) => (!a || b.end - b.start > a.end - a.start ? b : a), null);

  /** "Issuer.issue" to { file, symbol }. */
  function resolve(ref) {
    const [cls, method] = ref.split(".");
    const file = fileOf(cls);
    const symbol = file && longest(file.symbols.filter((s) => s.name === method));
    return symbol ? { file, symbol } : null;
  }
  const enclosing = (file, line) => file.symbols.find((s) => s.start <= line && line <= s.end);
  const markersOf = (kind) => C.files.flatMap((file) => file.markers.filter((m) => m.kind === kind).map((m) => ({ ...m, file })));

  /** The marked steps of one algorithm, in order: [{ id, line, text, file, symbol }]. */
  function algorithmSteps(alg) {
    return markersOf("Algorithm").flatMap((m) => m.ids.filter((id) => id.split(".")[0] === alg)
      .map((id) => ({ id, n: +id.split(".")[1], line: m.line, text: m.text, name: m.name, file: m.file, symbol: enclosing(m.file, m.line) })))
      .sort((a, b) => a.n - b.n);
  }

  // ---------------------------------------------------------------- colouring

  const WORDS = {
    java: "abstract assert boolean break byte case catch char class continue default do double else enum extends final finally float for if implements import instanceof int interface long new null package private protected public record return short static super switch synchronized this throw throws true try false var void while yield",
    sol: "address bool break bytes bytes32 calldata constant constructor contract else emit event external false for function if immutable import indexed internal is mapping memory modifier new private public pragma pure require return returns solidity storage string struct true uint uint8 uint64 uint256 view virtual while",
    js: "async await break case catch class const continue default delete do else false finally for function if in instanceof let new null of return static switch this throw true try typeof undefined var void while yield",
  };
  const WORD_SETS = Object.fromEntries(Object.entries(WORDS).map(([k, v]) => [k, new Set(v.split(" "))]));
  const TOKEN = /(\/\*[\s\S]*?\*\/|\/\/[^\n]*)|("(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'|`(?:\\.|[^`\\])*`)|(@\w+)|(\b\d[\w.]*\b)|([A-Za-z_$][\w$]*)/g;
  const cache = new Map();

  /** Coloured HTML of every line of a file. */
  function lines(file) {
    if (cache.has(file.name)) return cache.get(file.name);
    const ext = file.name.split(".").pop();
    const words = WORD_SETS[ext];
    let html = "";
    if (!words) {
      html = esc(file.text);
    } else {
      let last = 0;
      const span = (cls, t) => t.split("\n").map((x) => (x ? `<i class="${cls}">${esc(x)}</i>` : "")).join("\n");
      for (const m of file.text.matchAll(TOKEN)) {
        html += esc(file.text.slice(last, m.index));
        last = m.index + m[0].length;
        const t = m[0];
        if (m[1]) html += span("c", t);
        else if (m[2]) html += span("s", t);
        else if (m[3]) html += span("a", t);
        else if (m[4]) html += span("n", t);
        else if (words.has(t)) html += span("k", t);
        else if (file.text[last] === "(") html += span("f", t);
        else if (/^[A-Z][a-z]\w*/.test(t)) html += span("t", t);
        else html += esc(t);
      }
      html += esc(file.text.slice(last));
    }
    const out = html.split("\n");
    for (const m of file.markers) {
      const raw = file.text.split("\n")[m.line - 1];
      const pad = raw.match(/^\s*/)[0];
      out[m.line - 1] = `${pad}<span class="mk ${m.kind.toLowerCase()}"><i>//</i> <b>${esc(m.kind)}${m.ids.length ? " " + m.ids.join(" ") : ""}</b> <strong>${esc(m.name)}:</strong> <u>${esc(m.text)}</u></span>`;
    }
    if (out[out.length - 1] === "") out.pop();
    cache.set(file.name, out);
    return out;
  }

  /** A listing of lines from..to. focus = line to point at. */
  function listing(file, from, to, focus) {
    const marks = Object.fromEntries(file.markers.map((m) => [m.line, m.kind.toLowerCase()]));
    const all = lines(file);
    let html = "";
    for (let i = from; i <= Math.min(to, all.length); i++) {
      html += `<div class="ln${marks[i] ? " on-" + marks[i] : ""}${i === focus ? " focus" : ""}" data-line="${i}"><span class="no">${i}</span><code>${all[i - 1] || " "}</code></div>`;
    }
    return `<div class="listing" tabindex="0" role="region" aria-label="Code of ${esc(file.name)}">${html}</div>`;
  }

  /** The comment directly above a method belongs to it. */
  function withComment(file, start) {
    const text = file.text.split("\n");
    let i = start - 1;
    while (i > 0 && /^\s*(\/\/|\/\*\*|\*|@\w+|\/\*)/.test(text[i - 1])) i--;
    return i + 1;
  }

  function scrollToLine(box, line, smooth) {
    const row = $(`.ln[data-line="${line}"]`, box);
    const view = $(".listing", box);
    if (!row || !view) return;
    view.scrollTo({ top: row.offsetTop - view.clientHeight / 3, behavior: smooth ? "smooth" : "auto" });
  }

  const KIND_LABEL = { Technology: "Technologies", Technique: "Techniques", Algorithm: "Algorithms" };

  function copy(text, button) {
    const done = () => { const t = button.textContent; button.textContent = "Copied"; setTimeout(() => (button.textContent = t), 1400); };
    if (navigator.clipboard) navigator.clipboard.writeText(text).then(done, () => {});
  }

  // ---------------------------------------------------------------- panel beside a page

  const dock = $("#codeDock");
  const D = { mode: "", open: false, alg: "", page: "", flow: "", step: 0, view: null, last: {} };

  const PHASE_FLOW = (n, name) => ({ id: "phase-" + n, page: "Workflow", title: `Phase ${n}: ${name}`, algorithm: "P" + n });
  const PHASES = ["Setup", "Register", "Trust", "Issue", "Present", "Verify", "Revoke"].map((p, i) => PHASE_FLOW(i + 1, p));
  const flowsOf = (page) => (page === "Workflow" ? PHASES : C.flows.filter((f) => f.page === page));

  /** Steps of a flow, with registry calls opened up into the ledger class that runs and its contract. */
  function stepsOf(flow) {
    if (flow.algorithm) {
      return algorithmSteps(flow.algorithm).map((s) => ({ file: s.file, symbol: s.symbol, focus: s.line, note: s.text, label: s.id }));
    }
    const eth = window.ppssiState && window.ppssiState.ethereum;
    return flow.steps.flatMap((s) => {
      if (!s.ref.startsWith("ledger:")) return [{ ...resolve(s.ref), note: s.note }];
      const [, method, contract] = s.ref.split(":");
      return [{ ...resolve(`${eth ? "EthereumLedger" : "InMemoryLedger"}.${method}`), note: eth ? "Sends the transaction" : "Runs now: same rule as the contract, in memory" },
        { ...resolve(contract), note: s.note, contract: !eth }];
    }).filter((s) => s.file);
  }

  // the panel a page would only repeat: code sits under each algorithm on the Algorithms page
  const NO_PANEL = { code: ["Algorithms", "Source code"], workflow: ["Workflow"], algorithms: ["Algorithms"] };
  const hasPanel = () => D.mode !== "" && !NO_PANEL[D.mode].includes(D.page);

  function showDock() {
    const on = hasPanel();
    dock.hidden = !on;
    document.body.classList.toggle("dock-open", on);
    dock.classList.toggle("light", on && !D.open);
    if (on && D.open) ready.then(renderDock, codeMissing);
    else if (on) renderPanel();
  }

  /** The workflow or the algorithms of the page. */
  function renderPanel() {
    dock.innerHTML = window.ppssiPagePanel[D.mode](D.page, D.alg);
  }

  /** Opens one of "code", "workflow" and "algorithms", or closes them with "", staying where the person was on the page. */
  function setMode(mode) {
    const y = window.scrollY;
    const on = mode === "code";
    Object.assign(D, { mode, open: on, alg: "" });
    document.body.classList.toggle("code-on", on);
    $$("button.tile").forEach((t) => (t.disabled = !on));
    if (!on && D.page === "Source code") return window.ppssiGo(D.back || $(".page")); // draws the panel too
    window.ppssiPosition();
    showDock();
    if (on && D.page === "Algorithms") $("#algImpl").scrollIntoView({ block: "start" });
    else window.scrollTo(0, y);
  }

  function codeMissing() {
    const html = '<div class="code-missing">The source files are not packed with this server. Start it with <b>mvn compile exec:java</b> from the project folder.</div>';
    dock.innerHTML = html;
    $("#sourcePage").innerHTML = `<div class="panel">${html}</div>`;
  }

  function renderDock() {
    if (!D.open) return;
    const flows = flowsOf(D.page);
    if (!flows.length) return;
    const flow = flows.find((f) => f.id === D.flow) || flows[0];
    D.flow = flow.id;
    const steps = stepsOf(flow);
    D.step = Math.min(D.step, steps.length - 1);
    const s = D.view || steps[D.step];
    const from = s.symbol ? withComment(s.file, s.symbol.start) : 1;
    const to = s.symbol ? s.symbol.end : Infinity;
    const run = D.last[flow.id];
    dock.innerHTML = `
      <div class="dock-head">
        <div class="dock-flows" role="tablist">${flows.map((f) => `<button role="tab" data-flow="${f.id}" aria-selected="${f.id === flow.id}">${esc(f.title)}</button>`).join("")}</div>
        <button class="dock-x" data-close aria-label="Close code panel">&times;</button>
      </div>
      <div class="dock-body">
        <div class="dock-side">
          <div class="dock-run">${run ? `<b class="${run.ok ? "good" : "bad"}">${run.ok ? "Completed" : "Refused"}</b> at ${run.at}, ${run.ms} ms${run.error ? `<div class="bad">${esc(run.error)}</div>` : ""}
            ${run.tx.map((t) => `<button class="txl" data-src="${esc(t.src)}">Transaction ${t.n}: ${esc(t.call)}</button>`).join("")}` : flow.algorithm ? "The steps of this phase in the code" : "The methods this button runs, in order"}</div>
          <ol class="chain">${steps.map((x, i) => `<li><button data-step="${i}" class="${i === D.step && (!D.view || (D.view.file === x.file && D.view.symbol === x.symbol)) ? "active" : ""}">
            <span class="cn">${x.label ? x.label.split(".")[1] : i + 1}</span><span><b>${esc(className(x.file))}${x.symbol ? "." + esc(x.symbol.name) : ""}</b>
            <small>${esc(x.note)}</small><em>${esc(x.contract ? "Smart contract, used on Ethereum" : x.file.group)}</em></span></button></li>`).join("")}</ol>
        </div>
        <div class="dock-code">
          <div class="code-bar"><span class="path">${esc(s.file.path)}</span><span class="range">lines ${from} to ${Math.min(to, lines(s.file).length)}</span>
            <button data-copy>Copy</button><button data-full="${esc(s.file.name)}:${s.focus || s.symbol?.start || 1}">Open full file</button></div>
          ${listing(s.file, from, to, s.focus)}
        </div>
      </div>`;
    if (s.focus) scrollToLine($(".dock-code", dock), s.focus);
    const active = $(".chain .active", dock);
    if (active) active.scrollIntoView({ block: "nearest" });
    $("[data-copy]", dock).onclick = (e) => copy(s.file.text.split("\n").slice(from - 1, to).join("\n"), e.target);
  }

  /** Opens the panel at "Verifier.java:142". */
  function showLine(src) {
    ready.then(() => {
      const [name, line] = src.split(":");
      const file = C.byName[name];
      if (!file) return;
      const symbol = enclosing(file, +line);
      if (flowsOf(D.page).length) {
        // open it inside the button's own chain of calls when it is part of one
        const has = (f) => stepsOf(f).findIndex((s) => s.file === file && s.symbol === symbol);
        const flow = flowsOf(D.page).find((f) => has(f) >= 0);
        if (flow) Object.assign(D, { flow: flow.id, step: has(flow) });
        D.view = { file, symbol, focus: +line };
        renderDock();
      } else {
        openFile(name, +line);
      }
    }, codeMissing);
  }
  window.ppssiShowLine = showLine;

  dock.addEventListener("click", (e) => {
    const b = e.target.closest("button");
    if (!b) return;
    if (b.dataset.panelAlg) {
      Object.assign(D, { mode: "algorithms", alg: b.dataset.panelAlg });
      return hasPanel() ? renderPanel() : showDock();
    }
    if (b.dataset.flow) Object.assign(D, { flow: b.dataset.flow, step: 0, view: null });
    else if (b.dataset.step) Object.assign(D, { step: +b.dataset.step, view: null });
    else if ("close" in b.dataset) return setMode("");
    else if (b.dataset.full) { const [n, l] = b.dataset.full.split(":"); return openFile(n, +l); }
    else return;
    renderDock();
  });
  document.addEventListener("keydown", (e) => {
    // e.code is the key itself, so this also works with a Telugu keyboard layout
    const mode = { KeyC: "code", KeyW: "workflow", KeyA: "algorithms" }[e.code];
    if (mode && e.altKey && !e.ctrlKey && !e.metaKey && !e.shiftKey) {
      e.preventDefault();
      if (!e.repeat) setMode(D.mode === mode ? "" : mode);
      return;
    }
    if (e.key === "Escape" && D.mode && !e.target.closest("input, select, textarea")) setMode("");
  });
  document.addEventListener("click", (e) => {
    const b = e.target.closest("[data-src]");
    if (b) showLine(b.dataset.src);
    const p = e.target.closest("[data-panel]");
    if (p) setMode(D.mode === p.dataset.panel ? "" : p.dataset.panel);
  });

  // The panel follows the action that was just run.
  document.addEventListener("ppssi:action", (e) => {
    const a = e.detail;
    ready.then(() => {
      let id = a.action;
      if (id === "revoke" && a.body.by === "holder") id = "lost";
      if (id === "delete-credential" && a.body.by === "holder") id = "delete-own-credential";
      if (id === "photo" && D.page === "Attack tests") id = "forge";
      const flow = C.flows.find((f) => f.id === id);
      if (!flow) return;
      const ext = (caller) => { const p = caller.split("."); return p[p.length - 2] + ".java"; };
      const run = { ok: a.ok, error: a.error, ms: a.ms, at: new Date().toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", second: "2-digit" }),
        tx: (a.transactions || []).slice(0, 4).map((t) => ({ n: t.n, call: `${t.contract}.${t.function}`, src: t.caller ? `${ext(t.caller)}:${t.callerLine}` : "" })) };
      D.last[id] = run;
      if (id === "respond") D.last.verify = run;
      if (flow.page === D.page) {
        Object.assign(D, { flow: id, step: 0, view: null });
        renderDock();
      }
    }, () => {});
  });
  document.addEventListener("ppssi:page", (e) => {
    const page = e.detail.dataset.title;
    Object.assign(D, { page, flow: "", step: 0, view: null, alg: "" });
    if (page !== "Source code") D.back = e.detail;
    showDock();
    if (page === "Source code") ready.then(renderSource, codeMissing);
  });
  document.addEventListener("ppssi:phase", (e) => {
    if (D.page !== "Workflow" || !e.detail) return;
    Object.assign(D, { flow: "phase-" + e.detail, step: 0, view: null });
    if (C) renderDock();
  });
  document.addEventListener("ppssi:showphase", (e) => {
    Object.assign(D, { flow: "phase-" + e.detail, step: 0, view: null });
    ready.then(renderDock, codeMissing);
  });

  // ---------------------------------------------------------------- "Source code" page

  const X = { tab: "Files", file: "Verifier.java", line: 0, query: "" };

  function openFile(name, line) {
    Object.assign(X, { file: name, line: line || 0 });
    const page = $("#sourcePage").closest(".page");
    if (page.hidden) window.ppssiGo(page);
    else renderSource();
  }

  function sideFiles() {
    const groups = [...new Set(C.files.map((f) => f.group))];
    return groups.map((g) => `<div class="sg">${esc(g)}</div>${C.files.filter((f) => f.group === g).map((f) =>
      `<button class="sf-item ${f.name === X.file ? "active" : ""}" data-file="${esc(f.name)}"><span>${esc(f.name)}</span><small>${lines(f).length}</small></button>`).join("")}`).join("");
  }

  function sideMarkers(kind) {
    const list = markersOf(kind);
    const names = [...new Set(list.map((m) => (kind === "Algorithm" ? m.ids.map((i) => i.split(".")[0]) : [m.name])).flat())];
    if (kind === "Algorithm") names.sort((a, b) => a.localeCompare(b, "en", { numeric: true }));
    return names.map((n) => {
      const hits = kind === "Algorithm" ? algorithmSteps(n) : list.filter((m) => m.name === n);
      const title = kind === "Algorithm" ? `${n} ${window.ppssiAlgorithmName(n)}` : n;
      return `<div class="sg ${kind.toLowerCase()}">${esc(title)}</div>${hits.map((h) =>
        `<button class="sm-item ${h.file.name === X.file && h.line === X.line ? "active" : ""}" data-file="${esc(h.file.name)}" data-line="${h.line}">
          <span>${kind === "Algorithm" ? `<b>${h.n}.</b> ` : ""}${esc(h.text)}</span><small>${esc(h.file.name)}:${h.line}</small></button>`).join("")}`;
    }).join("");
  }

  function sideSearch() {
    const q = X.query.toLowerCase();
    const hits = [];
    for (const f of C.files) {
      f.text.split("\n").forEach((t, i) => {
        if (hits.length < 200 && t.toLowerCase().includes(q)) hits.push([f, i + 1, t.trim()]);
      });
    }
    return `<div class="sg">${hits.length >= 200 ? "First 200" : hits.length} result${hits.length === 1 ? "" : "s"}</div>` + hits.map(([f, l, t]) =>
      `<button class="sm-item ${f.name === X.file && l === X.line ? "active" : ""}" data-file="${esc(f.name)}" data-line="${l}"><span class="hit">${esc(t.slice(0, 110))}</span><small>${esc(f.name)}:${l}</small></button>`).join("");
  }

  const side = () => (X.query.length > 1 ? sideSearch() : X.tab === "Files" ? sideFiles() : sideMarkers(X.tab));

  function renderSource() {
    const root = $("#sourcePage");
    if (!root.firstElementChild) {
      root.innerHTML = `<div class="ide">
        <div class="ide-side">
          <input id="codeSearch" type="search" placeholder="Search all code" aria-label="Search all code">
          <div class="ide-tabs">${["Files", "Technology", "Technique", "Algorithm"].map((t) => `<button data-tab="${t}" class="${t.toLowerCase()}">${KIND_LABEL[t] || t}</button>`).join("")}</div>
          <div class="ide-list" id="ideList"></div>
        </div>
        <div class="ide-main" id="ideMain"></div>
        <div class="ide-outline" id="ideOutline"></div></div>`;
      $("#codeSearch").oninput = (e) => { X.query = e.target.value.trim(); $("#ideList").innerHTML = side(); };
      root.addEventListener("click", (e) => {
        const b = e.target.closest("button");
        if (!b) return;
        if (b.dataset.tab) {
          X.tab = b.dataset.tab;
          X.query = $("#codeSearch").value = "";
          drawSide(true);
        } else if (b.dataset.file) {
          Object.assign(X, { file: b.dataset.file, line: +b.dataset.line || 0 });
          drawSide();
          drawFile();
        } else if (b.dataset.jump) {
          X.line = +b.dataset.jump;
          drawFile(true);
        }
      });
    }
    drawSide();
    drawFile();
  }

  function drawSide(top) {
    const list = $("#ideList");
    const y = list.scrollTop;
    list.innerHTML = side();
    list.scrollTop = top ? 0 : y;
    $$(".ide-tabs button").forEach((b) => b.setAttribute("aria-pressed", b.dataset.tab === X.tab));
    const a = $(".active", list);
    if (a && !top) a.scrollIntoView({ block: "nearest" });
  }

  function drawFile(smooth) {
    const f = C.byName[X.file];
    const main = $("#ideMain");
    if (main.dataset.file !== f.name || !smooth) {
      main.dataset.file = f.name;
      main.innerHTML = `<div class="code-bar"><span class="path">${esc(f.path)}</span><span class="range">${lines(f).length} lines</span><button data-copyfile>Copy</button></div>
        ${f.about ? `<div class="about">${esc(f.about)}</div>` : ""}${listing(f, 1, Infinity, X.line)}`;
      $("[data-copyfile]", main).onclick = (e) => copy(f.text, e.target);
    } else {
      $$(".ln.focus", main).forEach((l) => l.classList.remove("focus"));
      $(`.ln[data-line="${X.line}"]`, main)?.classList.add("focus");
    }
    if (X.line) scrollToLine(main, X.line, smooth);
    $("#ideOutline").innerHTML = `${f.symbols.length ? `<div class="sg">Methods</div>${f.symbols.map((s) => `<button class="sf-item" data-jump="${s.start}"><span>${esc(s.name)}</span><small>${s.start}</small></button>`).join("")}` : ""}
      ${f.markers.length ? `<div class="sg">Marked in this file</div>${f.markers.map((m) => `<button class="mk-item ${m.kind.toLowerCase()}" data-jump="${m.line}">
        <b>${esc(m.kind)}${m.ids.length ? " " + m.ids.join(" ") : ""}</b><span>${esc(m.kind === "Algorithm" ? m.text : m.name)}</span></button>`).join("")}` : ""}`;
  }

  // ---------------------------------------------------------------- code under each algorithm

  /** Fills el with the real code of algorithm "P4"; returns after the links on the steps are set. */
  window.ppssiAlgorithmCode = (el, alg, stepEls) => ready.then(() => {
    const steps = algorithmSteps(alg);
    const views = [];
    for (const s of steps) {
      if (!views.some((v) => v.file === s.file && v.symbol === s.symbol)) views.push({ file: s.file, symbol: s.symbol });
    }
    let current = 0;
    const draw = (focus) => {
      const v = views[current];
      const from = withComment(v.file, v.symbol.start);
      el.innerHTML = `<div class="alg-code"><div class="dock-flows" role="tablist">${views.map((x, i) => `<button role="tab" data-v="${i}" aria-selected="${i === current}">${esc(className(x.file))}.${esc(x.symbol.name)}</button>`).join("")}</div>
        <div class="code-bar"><span class="path">${esc(v.file.path)}</span><span class="range">lines ${from} to ${v.symbol.end}</span><button data-full="1">Open full file</button></div>
        ${listing(v.file, from, v.symbol.end, focus)}</div>`;
      if (focus) scrollToLine(el, focus);
      $("[data-full]", el).onclick = () => openFile(v.file.name, focus || v.symbol.start);
      $$("[data-v]", el).forEach((b) => (b.onclick = () => { current = +b.dataset.v; draw(); }));
    };
    steps.forEach((s) => {
      const li = stepEls[s.n - 1];
      if (!li) return;
      const b = document.createElement("button");
      b.className = "src code-only";
      b.textContent = `${s.file.name}:${s.line}`;
      b.title = "Show this step in the code";
      b.onclick = () => {
        current = views.findIndex((v) => v.file === s.file && v.symbol === s.symbol);
        draw(s.line);
        el.scrollIntoView({ block: "nearest", behavior: "smooth" });
      };
      $(".stt", li).appendChild(b);
    });
    draw();
  }, () => { el.innerHTML = '<div class="code-missing">The source files are not packed with this server.</div>'; });

  /** The feature tiles on the Overview page open the code that does it. */
  window.ppssiOpenMarker = (kind, name) => ready.then(() => {
    const m = markersOf(kind).find((x) => x.name === name);
    if (!m) return;
    X.tab = kind;
    X.query = "";
    if ($("#codeSearch")) $("#codeSearch").value = "";
    openFile(m.file.name, m.line);
  }, codeMissing);
  document.addEventListener("click", (e) => {
    const b = e.target.closest("[data-marker]");
    if (b) window.ppssiOpenMarker(b.dataset.kind, b.dataset.marker);
  });
  ready.then(() => {
    $$("[data-count]").forEach((el) => {
      const k = el.dataset.count;
      el.textContent = k === "contracts" ? C.files.filter((f) => f.name.endsWith(".sol")).length
        : k === "algorithms" ? new Set(markersOf("Algorithm").flatMap((m) => m.ids.map((i) => i.split(".")[0]))).size : el.textContent;
    });
  }, () => {});
})();
