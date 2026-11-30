(() => {
  const GOLDEN_ANGLE = 137.508;
  const BASE_HUE = 195;

  function resolveTierIndex(tierCode) {
    const suffix = String(tierCode || "").trim().toUpperCase().replace(/^TIER_/, "");

    if (/^[A-Z]$/.test(suffix)) {
      return suffix.charCodeAt(0) - 65;
    }
    if (/^\d+$/.test(suffix)) {
      return Math.max(0, Number.parseInt(suffix, 10) - 1);
    }

    let hash = 0;
    for (let i = 0; i < suffix.length; i++) {
      hash = (hash * 31 + suffix.charCodeAt(i)) >>> 0;
    }
    return hash;
  }

  function computeTierPalette(tierCode) {
    const index = resolveTierIndex(tierCode);
    const hue = Math.round((BASE_HUE + index * GOLDEN_ANGLE) % 360);
    const band = Math.floor(index / 10) % 3;
    const saturation = [72, 58, 82][band];
    return {
      bg: `hsl(${hue}, ${saturation}%, 93%)`,
      text: `hsl(${hue}, ${Math.min(saturation + 8, 88)}%, 26%)`,
      border: `hsl(${hue}, ${saturation}%, 74%)`,
      cellBg: `hsla(${hue}, ${saturation}%, 48%, 0.12)`,
      cellHoverBg: `hsla(${hue}, ${saturation}%, 48%, 0.20)`
    };
  }

  function applyTierColors(root = document) {
    root.querySelectorAll("[data-tier-code]").forEach((el) => {
      const tierCode = el.dataset.tierCode;
      if (!tierCode) {
        return;
      }
      const palette = computeTierPalette(tierCode);
      el.style.setProperty("--tier-bg", palette.bg);
      el.style.setProperty("--tier-text", palette.text);
      el.style.setProperty("--tier-border", palette.border);
      el.style.setProperty("--tier-cell-bg", palette.cellBg);
      el.style.setProperty("--tier-cell-hover-bg", palette.cellHoverBg);
    });
  }

  window.applyTierColors = applyTierColors;
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", () => applyTierColors());
  } else {
    applyTierColors();
  }
})();