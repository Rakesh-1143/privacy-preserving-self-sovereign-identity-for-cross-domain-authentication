// The seven steps of one certificate, in one line on top of every portal page. Which steps are done is read from
// the server's state for the wallet that is chosen; the bar only guides, the protocol does not depend on it.
// The holder and the verifier appear twice because one asks and the other answers.
"use strict";

(() => {
  const $ = (s, el = document) => el.querySelector(s);
  const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const STEPS = [
    { page: "Consortium", name: "Set up the network" },
    { page: "Holder wallet", name: "Request a certificate" },
    { page: "Organisation", name: "Issue the certificate" },
    { page: "Verifier", name: "Ask for proof" },
    { page: "Holder wallet", name: "Share the proof" },
    { page: "Verifier", name: "See the result" },
    { page: "Holder wallet", name: "Revoke, if needed" },
  ];
  const PAGES = ["Consortium", "Domain authority", "Organisation", "Holder wallet", "Verifier"];
  const SEEN = "ppssi-seen-results";
  let S = null, sel = {}, page = "";

  const seen = () => { try { return JSON.parse(localStorage.getItem(SEEN)) || []; } catch { return []; } };
  const key = (r) => r.id + "@" + r.at;
  function markSeen(r) {
    if (!seen().includes(key(r))) localStorage.setItem(SEEN, JSON.stringify([...seen(), key(r)].slice(-100)));
  }

  /** Step 1 is done when someone can issue and someone can verify; until then it says what is missing. */
  function setup() {
    const issuers = S.orgs.filter((o) => o.role === "issuer");
    if (!S.orgs.length) return { page: "Consortium", text: "Press Load sample network, or register organisations yourself on the Organisation page.", at: "#seedBtn" };
    if (!issuers.length) return { page: "Organisation", text: "Register an organisation that issues certificates.", at: "#orgNewBtn" };
    if (!issuers.some((o) => o.accredited.length)) {
      const a = S.applications.find((x) => x.status === "pending");
      return a ? { page: "Domain authority", text: `Approve the application of ${a.orgName}.`, choose: { da: a.domain }, at: "#daApps" }
        : { page: "Organisation", text: `Apply for accreditation as ${issuers[0].name}.`, choose: { org: issuers[0].id }, at: "[data-apply]" };
    }
    if (!S.orgs.some((o) => o.role === "verifier")) return { page: "Organisation", text: "Register an organisation that verifies certificates.", at: "#orgNewBtn" };
    return null;
  }

  /** A verifier whose domain accepts this certificate; the chosen one if it does. */
  function verifierFor(c) {
    const list = S.orgs.filter((o) => o.role === "verifier");
    const accepts = (o) => o.domain === c.issuerDomain || S.domains.find((d) => d.id === o.domain)?.trust
      .some((t) => t.type === c.type && t.issuerDomain === c.issuerDomain && t.trusted);
    return list.find((o) => o.id === sel.v && accepts(o)) || list.find(accepts) || list.find((o) => o.id === sel.v) || list[0];
  }

  /** What is done, which step is next and what to do there. */
  function journey() {
    const done = Array(7).fill(false);
    const at = (n, x) => ({ done, now: n, title: "", ...x });
    const missing = setup();
    if (missing) return at(1, missing);
    done[0] = true;
    const w = S.wallets.find((x) => x.id === sel.w) || S.wallets[0];
    if (!w) return at(2, { text: "Create a wallet with a name, then request a certificate.", at: "#wForm" });
    const req = S.issueRequests.filter((r) => r.wallet === w.id && r.status !== "rejected").pop();
    const c = req && req.status === "pending" ? null : w.credentials.find((x) => req && x.id === req.credential) || w.credentials[w.credentials.length - 1];
    if (!c && !req) return at(2, { title: w.name, choose: { w: w.id }, text: "Choose the organisation and the certificate, then press Send request.", at: "#reqForm" });
    done[1] = true;
    const typeName = (id) => S.types.find((t) => t.id === id)?.title || id;
    if (!c) {
      return at(3, { title: `${w.name} · ${typeName(req.type)}`, choose: { org: req.org }, text: `As ${req.orgName}, fill in the details and press Sign and issue.`, at: `[data-issue="${req.id}"]` });
    }
    done[2] = true;
    const title = `${w.name} · ${c.title}`;
    const asked = S.verifyRequests.filter((r) => r.type === c.type && new Date(r.at) >= new Date(c.at)
      && (r.status === "open" || (r.wallet === w.id && r.credential === c.id))).pop();
    const expired = asked && asked.status === "open" && new Date(asked.expires) < new Date();
    const v = verifierFor(c);
    done[6] = c.status !== "active";
    if (!asked || expired) {
      return at(4, { title, choose: { v: v.id, vrType: c.type }, at: "#vrForm",
        text: (expired ? "The last request expired after 5 minutes. " : done[6] ? "The certificate is cancelled. Ask again to see that it is refused: " : "")
          + `As ${v.name}, tick only the details you need and press Create request.` });
    }
    done[3] = true;
    if (asked.status === "open") return at(5, { title, choose: { w: w.id }, text: `Check what ${asked.verifierName} will see and press Share proof, within 5 minutes.`, at: `[data-present="${asked.id}"]` });
    done[4] = true;
    if (page === "Verifier" && sel.v === asked.verifier) markSeen(asked);
    if (!seen().includes(key(asked))) return at(6, { title, choose: { v: asked.verifier }, text: `See what ${asked.verifierName} decided.`, at: `[data-vr="${asked.id}"]` });
    done[5] = true;
    if (done[6] && asked.result.headline !== "REVOKED") {
      return at(4, { title, choose: { v: asked.verifier, vrType: c.type }, at: "#vrForm", text: "The certificate is now cancelled. Ask for proof again to see that it is refused." });
    }
    if (done[6]) return at(0, { title, text: `Finished: ${asked.result.headline}. Request another certificate to start again.`, page: "Holder wallet", at: "#reqForm" });
    return at(7, { title, choose: { w: w.id }, optional: true, at: `[data-revoke="${c.id}"]`,
      text: `Finished: ${asked.result.headline}. Only if the certificate is lost, press Report lost; if it is wrong, the organisation presses Revoke.` });
  }

  function render(state, chosen) {
    S = state;
    sel = chosen;
    draw();
  }

  function draw() {
    const bar = $("#stepsBar");
    bar.hidden = !S || !PAGES.includes(page);
    document.querySelectorAll(".step-now").forEach((e) => e.classList.remove("step-now"));
    if (bar.hidden) return;
    const j = journey();
    const to = j.page || STEPS[j.now - 1].page;
    const html = `<ol>${STEPS.map((s, i) => `<li class="${i + 1 === j.now ? "now" : j.done[i] ? "done" : ""}"${i + 1 === j.now ? ' aria-current="step"' : ""}>
        <button data-step-page="${s.page}"><span class="sn">${j.done[i] && i + 1 !== j.now ? "&#10003;" : i + 1}</span><span><b>${s.name}</b><small>${s.page}</small></span></button></li>`).join("")}</ol>
      <div class="steps-next"><span>${j.title ? `<em>${esc(j.title)}</em>` : ""}${j.now && !j.optional ? `<b>Step ${j.now}.</b> ` : ""}${esc(j.text)}</span>
        ${to === page ? "" : `<button class="${j.optional || !j.now ? "ghost" : "primary"} small" data-step-go>Go to ${to} &rarr;</button>`}</div>`;
    if (bar.dataset.html !== html) bar.innerHTML = bar.dataset.html = html;
    if (to === page && j.at && !j.optional) target(j)?.classList.add("step-now");
  }

  /** The panel or form on the open page where the step is done. */
  function target(j) {
    const el = $(`.page[data-title="${page}"] ${j.at}`);
    return el && (el.matches("button, #wForm") ? el : el.closest(".issue-form, .present, .vr-item, .panel") || el);
  }

  $("#stepsBar").addEventListener("click", (e) => {
    const b = e.target.closest("button");
    if (!b) return;
    const j = journey();
    const to = "stepGo" in b.dataset ? j.page || STEPS[j.now - 1].page : b.dataset.stepPage;
    // the right party is chosen when the step that is next opens; an earlier step only opens its page
    if (j.choose && to === (j.page || STEPS[j.now - 1]?.page)) window.ppssiChoose(j.choose);
    window.ppssiGo($(`.page[data-title="${to}"]`));
    const el = $(".step-now");
    if (el) el.scrollIntoView({ block: "nearest" });
  });
  document.addEventListener("ppssi:page", (e) => {
    page = e.detail.dataset.title;
    draw();
  });
  setInterval(draw, 10000); // a request expires after 5 minutes

  window.ppssiSteps = { render };
})();
