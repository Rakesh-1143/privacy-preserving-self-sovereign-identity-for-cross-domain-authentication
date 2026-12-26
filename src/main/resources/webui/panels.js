// The workflow and the algorithms of one page, shown beside it (Alt + W and Alt + A).
//  - PAGES says, for every page, which messages of the workflow happen there and which algorithm steps run there.
//  - The algorithms themselves are the ones of the Algorithms page (design.js); nothing is written twice.
// code.js opens and closes the panel, so only one of code, workflow and algorithms is open at a time.
"use strict";

(() => {
  /** true puts "Workflow" and "Algorithms" buttons at the top of every page; false leaves only the shortcuts. */
  const SHOW_BUTTONS = false;

  const DID = "DIDRegistry", TRUST = "TrustRegistry", REVOKE = "RevocationRegistry";
  const step = (from, to, text) => ({ from, to, text });

  // flow: phase number -> messages in order. algs: algorithm -> the steps that run from this page ("all" = every step).
  const PAGES = {
    Consortium: {
      flow: {
        1: [step("Consortium", TRUST, "Admits a new domain and records its authority's account."),
          step("Domain authority", "Domain authority", "Runs Setup: the domain's own public parameters."),
          step("Domain authority", DID, "Publishes the parameters as the domain's W3C DID document."),
          step("Consortium", TRUST, "Can suspend a domain. Every verifier then stops trusting it."),
          step("Consortium", TRUST, "Can delete a domain without organisations. The registry keeps it as suspended.")],
      },
      next: "Next: organisations register on the Organisation page.",
      algs: { P1: "all" },
    },
    "Domain authority": {
      flow: {
        2: [step("Organisation", "Domain authority", "Applies to issue a certificate type."),
          step("Domain authority", TRUST, "Approves it: the organisation is now an accredited issuer of that type."),
          step("Domain authority", TRUST, "Can withdraw the accreditation later.")],
        3: [step("Domain authority", TRUST, "Chooses which certificate types of other domains its own domain accepts.")],
      },
      next: "Next: the accredited organisation can issue, and verifiers read the trust rules.",
      algs: { P2: [4], P3: [1] },
    },
    Organisation: {
      flow: {
        2: [step("Organisation", "Organisation", "Makes its secret key and its public key Z."),
          step("Organisation", DID, "Publishes its DID with the key Z."),
          step("Organisation", "Domain authority", "Applies for accreditation, one certificate type at a time or all together."),
          step("Organisation", DID, "Can be deleted: its DID is deactivated, and nothing it signed is accepted any more.")],
        4: [step("Holder wallet", "Organisation", "Asks for a certificate and proves it owns a fresh key."),
          step("Organisation", "Organisation", "Checks the key proof and the values, then signs every attribute."),
          step("Organisation", "Holder wallet", "Sends the W3C Verifiable Credential. The wallet checks it before storing it.")],
        7: [step("Organisation", REVOKE, "Cancels a wrong certificate by publishing that certificate's key."),
          step("Organisation", REVOKE, "Deletes a certificate: an active one is cancelled here first, then erased.")],
      },
      next: "Next: the holder shows the certificate to a verifier of any domain.",
      algs: { P2: [1, 2, 3], P4: [4, 5, 6, 7, 8], P7: [1, 2], D2: "all", D4: "all", D5: "all" },
    },
    "Holder wallet": {
      flow: {
        4: [step("Organisation", "Holder wallet", "Sends a one-time nonce."),
          step("Holder wallet", "Holder wallet", "Makes a new key for this certificate only."),
          step("Holder wallet", "Organisation", "Sends the request with a proof that it owns the key.")],
        5: [step("Verifier", "Holder wallet", "Asks for some details, with a one-time nonce."),
          step("Holder wallet", "Holder wallet", "The person ticks what to share. Everything else stays hidden."),
          step("Holder wallet", "Verifier", "Sends the proof under a new pseudonym, for this verifier only.")],
        7: [step("Holder wallet", REVOKE, "Reports a lost certificate, with a proof that it is the owner."),
          step("Holder wallet", REVOKE, "Deletes a certificate or the wallet: active ones are reported lost first, then erased.")],
      },
      next: "Next: the verifier checks the proof on the Verifier page.",
      algs: { P4: [1, 2, 3], P5: "all", P7: [3, 4], D6: "all" },
    },
    Verifier: {
      flow: {
        5: [step("Verifier", "Holder wallet", "Asks for a certificate type and only the details it needs, with a one-time nonce.")],
        6: [step("Holder wallet", "Verifier", "Sends the proof. Its format, receiver and nonce are checked first."),
          step(DID, "Verifier", "Gives the issuer's key Z and its domain's parameters."),
          step(TRUST, "Verifier", "Is the issuer accredited, and does this domain accept that type?"),
          step("Verifier", "Verifier", "Checks the details, the expiry date and the signature (DisIMS Check)."),
          step(REVOKE, "Verifier", "Gives the cancelled keys. The certificate must not be one of them."),
          step("Verifier", "Verifier", "Shows VALID, or the first check that failed.")],
      },
      next: "A certificate picture goes through the same checks, after the picture itself is compared (P8).",
      algs: { P6: "all", P8: "all", P3: [2], P7: [5], D7: "all" },
    },
    "Attack tests": {
      flow: {
        1: [step("Consortium", TRUST, "The test network admits three domains.")],
        2: [step("Organisation", DID, "Test issuers and banks register. One issuer is left without accreditation.")],
        3: [step("Domain authority", TRUST, "Finance accepts degrees from education, but not medical certificates.")],
        4: [step("Organisation", "Holder wallet", "A degree is issued to the student.")],
        5: [step("Holder wallet", "Verifier", "The degree is shown twice. The two visits cannot be linked.")],
        6: [step("Attacker", "Verifier", "Sends a copied proof, an altered degree and a certificate from the unaccredited issuer. All are rejected."),
          step("Attacker", "Verifier", "Edits a certificate picture. The changed area is found.")],
        7: [step("Organisation", REVOKE, "Cancels a wrong certificate. It is rejected from then on."),
          step("Holder wallet", REVOKE, "Reports a lost certificate. A re-issued one is accepted.")],
      },
      next: "The tests use their own network, so they do not change the portals.",
      algs: { P6: "all", P8: "all", P1: "all", P2: "all", P3: "all", P4: "all", P5: "all", P7: "all", D7: "all" },
    },
    Blockchain: {
      flow: {
        1: [step("Consortium", TRUST, "registerDomain, setDomainActive"), step("Domain authority", DID, "register, for the domain's parameters")],
        2: [step("Organisation", DID, "register, for the organisation's DID; deactivate, when it is deleted"), step("Domain authority", TRUST, "accreditIssuer")],
        3: [step("Domain authority", TRUST, "setCrossDomainTrust")],
        7: [step("Organisation", REVOKE, "revokeByIssuer"), step("Holder wallet", REVOKE, "reportLost")],
      },
      next: "Issue and Present write nothing here, so no personal detail reaches the blockchain. Verify only reads.",
      algs: { P1: [1, 5], P2: [3, 4], P3: [1], P7: [1, 2, 4] },
    },
  };

  const esc = (s) => s.replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));
  const design = () => window.ppssiDesign;
  const find = (key) => (key[0] === "D" ? design().BASE : design().ALGS)[+key.slice(1) - 1];
  const head = (title, page) => `<div class="side-head"><div><h2>${title}</h2><div class="sub">${esc(page)}</div></div>
    <button class="side-x" data-close aria-label="Close panel">&times;</button></div>`;
  const party = (name) => `<span class="party${/Registry$/.test(name) ? " chain" : name === "Attacker" ? " attack" : ""}">${name}</span>`;
  const algButton = (n) => `<button class="link" data-panel-alg="P${n}">P${n} ${find("P" + n).name}</button>`;

  function workflow(page) {
    const own = PAGES[page];
    const phases = design().PHASES;
    const strip = `<ol class="phase-strip" aria-label="The 7 phases">${phases.map((p) => `<li class="${!own || own.flow[p.n] ? "on" : ""}"><span>${p.n}</span>${p.name}</li>`).join("")}</ol>`;
    const body = phases.filter((p) => !own || own.flow[p.n]).map((p) => `<section class="wp">
      <div class="wp-head"><span class="pn">${p.n}</span><h3>${p.name}</h3>${algButton(p.alg)}</div>
      <ol>${own ? own.flow[p.n].map((s) => `<li><div class="wp-who">${party(s.from)}${s.to === s.from ? "" : `<span class="wp-arrow" aria-label="to">&rarr;</span>${party(s.to)}`}</div><div>${esc(s.text)}</div></li>`).join("")
        : p.what.map((w) => `<li><div>${w}</div></li>`).join("")}</ol></section>`).join("");
    return `${head(own ? "Workflow of this page" : "Workflow of the project", page)}<div class="side-body">${strip}${body}
      ${own ? `<div class="hint">${own.next}</div>` : ""}</div>`;
  }

  function algorithms(page, picked) {
    const own = PAGES[page];
    const d = design();
    const keys = own ? Object.keys(own.algs) : [...d.ALGS.map((a) => "P" + a.n), ...d.BASE.map((a) => "D" + a.n)];
    // an algorithm opened from the workflow is shown even when this page only takes part in it
    const key = picked && (find(picked)) ? picked : keys[0];
    const a = find(key);
    const runs = own && own.algs[key];
    const here = (i) => runs === "all" || (runs && runs.includes(i));
    const group = (title, list) => (list.length ? `<div class="sec-title">${title}</div><div class="alg-tabs">${list.map((k) =>
      `<button data-panel-alg="${k}" aria-pressed="${k === key}"><span class="an">${k}</span>${find(k).name}</button>`).join("")}</div>` : "");
    const box = document.createElement("ol");
    box.className = "steps";
    box.innerHTML = d.stepsHtml(a.steps, a.flow, key[0] === "D" ? "base" : a.origin);
    const partly = Array.isArray(runs);
    if (partly) [...box.children].forEach((li, i) => li.classList.add(here(i + 1) ? "here" : "elsewhere"));
    return `${head(own ? "Algorithms of this page" : "All algorithms", page)}<div class="side-body">
      ${group("Proposed (PPSSI-CDA)", keys.filter((k) => k[0] === "P"))}${group("Base paper (DisIMS)", keys.filter((k) => k[0] === "D"))}
      <div class="ap-head"><h3>${key} ${a.name}</h3>${d.tag(key[0] === "D" ? "base" : a.origin)}</div>
      ${partly ? `<div class="sub">${runs.length === 1 ? "The highlighted step runs" : "The highlighted steps run"} from this page. The others run on other pages.</div>` : ""}
      <div class="io"><div class="io-box"><div class="io-k">Input</div><ul>${a.input.map((x) => `<li>${x}</li>`).join("")}</ul></div>
        <div class="io-box out"><div class="io-k">Output</div><ul>${a.output.map((x) => `<li>${x}</li>`).join("")}</ul></div></div>
      <div class="sec-title">Steps</div>${box.outerHTML}
      <div class="vs${a.base ? "" : " one"}">${a.base ? `<div><div class="io-k">Base paper</div>${a.base}</div>` : ""}<div><div class="io-k">PPSSI-CDA</div>${a.ours}</div></div></div>`;
  }

  window.ppssiPagePanel = { workflow, algorithms, pages: PAGES };

  if (SHOW_BUTTONS) {
    document.querySelector(".top-nav").insertAdjacentHTML("afterbegin",
      '<button class="ghost" data-panel="workflow">Workflow</button><button class="ghost" data-panel="algorithms">Algorithms</button>');
  }
})();
