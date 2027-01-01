// Lightweight progressive enhancements for MultisenseMagic Pages
document.addEventListener("DOMContentLoaded", () => {
  // 1. Copy SHA-256 checksum
  const copyBtn = document.getElementById("copy-sha-btn");
  const shaEl = document.getElementById("apk-sha256");
  if (copyBtn && shaEl) {
    copyBtn.addEventListener("click", async () => {
      const value = shaEl.dataset.full || shaEl.textContent.trim();
      try {
        await navigator.clipboard.writeText(value);
        copyBtn.textContent = "Copied";
        setTimeout(() => (copyBtn.textContent = "Copy"), 1800);
      } catch {
        const range = document.createRange();
        range.selectNodeContents(shaEl);
        const sel = window.getSelection();
        sel.removeAllRanges();
        sel.addRange(range);
      }
    });
  }

  // 2. Toggle Samsung Galaxy install guide
  const installBtn = document.getElementById("install-toggle-btn");
  const installSteps = document.getElementById("install-steps");
  if (installBtn && installSteps) {
    installBtn.addEventListener("click", () => {
      const open = installSteps.classList.toggle("open");
      installBtn.setAttribute("aria-expanded", String(open));
      installBtn.textContent = open
        ? "Hide Samsung Galaxy install steps"
        : "How to install on Samsung Galaxy";
    });
  }

  // 3. Measurement explorer filter
  const filterBtns = document.querySelectorAll("[data-filter]");
  const cards = document.querySelectorAll("[data-tier]");
  if (filterBtns.length && cards.length) {
    filterBtns.forEach((btn) => {
      btn.addEventListener("click", () => {
        const target = btn.getAttribute("data-filter");
        filterBtns.forEach((b) => b.classList.remove("active"));
        btn.classList.add("active");
        cards.forEach((card) => {
          const tier = card.getAttribute("data-tier");
          const show = target === "all" || tier.split(" ").includes(target);
          card.classList.toggle("hidden", !show);
        });
      });
    });
  }

  // 4. Interactive Two-Point Spring-Scale calculator (feasibility.html)
  const f0Input = document.getElementById("calc-f0");
  const mRefInput = document.getElementById("calc-mref");
  const f1Input = document.getElementById("calc-f1");
  const f2Input = document.getElementById("calc-f2");
  const outEl = document.getElementById("calc-result");
  const noteEl = document.getElementById("calc-note");

  function updateSpringCalc() {
    if (!f0Input || !mRefInput || !f1Input || !f2Input || !outEl || !noteEl) return;
    const f0 = parseFloat(f0Input.value);
    const mRef = parseFloat(mRefInput.value);
    const f1 = parseFloat(f1Input.value);
    const f2 = parseFloat(f2Input.value);

    if ([f0, mRef, f1, f2].some((v) => !Number.isFinite(v) || v <= 0)) {
      outEl.textContent = "-- g";
      noteEl.textContent = "Enter positive numbers for all four fields.";
      return;
    }
    if (f1 >= f0) {
      outEl.textContent = "Invalid";
      noteEl.textContent = "Reference frequency f1 must be lower than unloaded baseline f0.";
      return;
    }
    if (f2 >= f0) {
      outEl.textContent = "Invalid";
      noteEl.textContent = "Adding mass cannot raise natural frequency above f0.";
      return;
    }

    const denom = Math.pow(f0 / f1, 2) - 1;
    const est = mRef * (Math.pow(f0 / f2, 2) - 1) / denom;
    const effPhoneMass = mRef / denom;
    const low = est * 0.8;
    const high = est * 1.2;

    outEl.textContent = `~${est.toFixed(0)} g`;
    noteEl.textContent = `Estimated range ±20%: ${low.toFixed(0)}–${high.toFixed(0)} g  •  Implied effective phone+foam mass: ~${effPhoneMass.toFixed(0)} g`;
  }

  [f0Input, mRefInput, f1Input, f2Input].forEach((el) => {
    if (el) el.addEventListener("input", updateSpringCalc);
  });
  updateSpringCalc();
});
