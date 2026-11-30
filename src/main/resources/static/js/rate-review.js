/* Transaction Review Diff Modal
   Displays staged in-memory fare and rate-tier changes from DraftStateManager before batch submission. */

(function () {
  "use strict";

  const DRAFT_ENDPOINT = "/fares/drafts";
  const SAVED_FEEDBACK_KEY = "staged_Toast";

  const OD_HEADERS = [
    "Origin",
    "Destination",
    "Product / Tier",
    "Original Rate",
    "New Rate"
  ];

  const ZONAL_HEADERS = [
    "Product",
    "Origin Zone",
    "Destination Zone",
    "Original Rate",
    "New Rate"
  ];

  function formatPrice(price) {
    const parsed = Number(price);
    return Number.isFinite(parsed) ? "$" + parsed.toFixed(2) : "$0.00";
  }

  function normalizeTierCode(tierCode) {
    return String(tierCode ?? "").trim().toUpperCase();
  }

  function getActiveGridContext() {
    const table = document.querySelector(".fare-matrix-table");
    if (!table) {
      return { table: null, tenantCode: "", gridMode: "OD", filterValue: "" };
    }

    return {
      table: table,
      tenantCode: (table.dataset.tenant || "").trim(),
      gridMode: (table.dataset.gridMode || "OD").trim().toUpperCase(),
      filterValue: (table.dataset.filterValue || "").trim()
    };
  }

  // Expands Zonal tier drafts across every matching active zone cell on the matrix,
  // or returns O-D cell drafts unchanged.
  function collectReviewEntries(draftManager) {
    if (!draftManager) return [];

    const { table, tenantCode, gridMode, filterValue } = getActiveGridContext();

    if (gridMode === "ZONAL") {
      const tierChanges = typeof draftManager.getPendingTierChanges === "function"
        ? draftManager.getPendingTierChanges()
        : [];
      const createdTiers = typeof draftManager.getPendingCreatedTiers === "function"
        ? draftManager.getPendingCreatedTiers()
        : [];

      if ((tierChanges.length === 0 && createdTiers.length === 0) || !table) {
        return [];
      }

      const tierMap = new Map();
      tierChanges.forEach(function (tierChange) {
        const code = normalizeTierCode(tierChange.tierCode);
        if (code) {
          tierMap.set(code, {
            ...tierChange,
            actionType: tierChange.actionType || "GLOBAL_TIER"
          });
        }
      });

      const createdMap = new Map();
      createdTiers.forEach(function (createdTier) {
        const code = normalizeTierCode(createdTier.tierCode);
        if (code) {
          const entry = {
            ...createdTier,
            actionType: "TIER_CREATE"
          };
          createdMap.set(code, entry);
          tierMap.set(code, entry);
        }
      });

      const expanded = [];
      const seenCoords = new Set();
      const cells = Array.from(table.querySelectorAll("td.fare-cell-container"));
      const cellByCoord = new Map();

      cells.forEach(function (cell) {
        const origin = cell.dataset.rowKey || "";
        const destination = cell.dataset.colKey || "";
        if (origin && destination) {
          cellByCoord.set(origin + "::" + destination, cell);
        }

        if (cell.dataset.status !== "ACTIVE") return;

        const cellTierCode = normalizeTierCode(cell.dataset.tierCode);
        if (!cellTierCode) return;

        const tierChange = tierMap.get(cellTierCode);
        if (!tierChange) return;

        seenCoords.add(origin + "::" + destination);
        expanded.push({
          gridMode: "ZONAL",
          tenantCode: tenantCode,
          product: filterValue || tierChange.product || "",
          origin: origin,
          destination: destination,
          tierCode: cellTierCode,
          tierName: tierChange.displayName || cellTierCode,
          originalValue: cell.dataset.originalPrice ?? tierChange.originalValue,
          newValue: tierChange.newValue,
          actionType: tierChange.actionType || "GLOBAL_TIER"
        });
      });

      createdMap.forEach(function (createdTier, code) {
        if (!Array.isArray(createdTier.pairs)) return;

        createdTier.pairs.forEach(function (pair) {
          const origin = String(pair?.rowKey ?? pair?.origin ?? "").trim();
          const destination = String(pair?.colKey ?? pair?.destination ?? "").trim();
          if (!origin || !destination) return;

          const coordKey = origin + "::" + destination;
          if (seenCoords.has(coordKey)) return;

          const matchingCell = cellByCoord.get(coordKey);
          if (matchingCell && matchingCell.dataset.status !== "ACTIVE") return;

          seenCoords.add(coordKey);
          expanded.push({
            gridMode: "ZONAL",
            tenantCode: tenantCode,
            product: filterValue || createdTier.product || "",
            origin: origin,
            destination: destination,
            tierCode: code,
            tierName: createdTier.displayName || code,
            originalValue: matchingCell?.dataset.originalPrice ?? createdTier.originalValue,
            newValue: createdTier.newValue,
            actionType: "TIER_CREATE"
          });
        });
      });

      return expanded;
    }

    const odChanges = typeof draftManager.getPendingChanges === "function"
      ? draftManager.getPendingChanges()
      : [];

    return odChanges.map(function (change) {
      return {
        ...change,
        gridMode: "OD"
      };
    });
  }

  function syncReviewTableHeaders(isZonal) {
    const headerCells = document.querySelectorAll("#rateReviewModal thead th");
    if (headerCells.length !== 5) return;

    const labels = isZonal ? ZONAL_HEADERS : OD_HEADERS;
    labels.forEach(function (label, index) {
      headerCells[index].textContent = label;
    });
  }

  // Populate the review modal with all currently staged fare or tier changes.
  function renderReviewTable(entries) {
    const tableBody = document.getElementById("rateReviewTableBody");
    const changeCount = document.getElementById("rateReviewChangeCount");

    if (!tableBody || !changeCount) return;

    const { gridMode } = getActiveGridContext();
    const isZonal = entries.length > 0
      ? entries[0].gridMode === "ZONAL"
      : gridMode === "ZONAL";

    syncReviewTableHeaders(isZonal);
    tableBody.replaceChildren();
    changeCount.textContent = String(entries.length);

    if (entries.length === 0) {
      const row = document.createElement("tr");
      const cell = document.createElement("td");

      cell.colSpan = 5;
      cell.className = "text-center text-muted py-4";
      cell.textContent = "No pending rate changes to display.";

      row.appendChild(cell);
      tableBody.appendChild(row);
      return;
    }

    entries.forEach(function (entry) {
      const row = document.createElement("tr");

      const values = isZonal
        ? [
            entry.product,
            entry.origin,
            entry.destination,
            formatPrice(entry.originalValue ?? entry.originalPrice),
            formatPrice(entry.newValue ?? entry.newPrice)
          ]
        : [
            entry.origin,
            entry.destination,
            entry.product,
            formatPrice(entry.originalValue ?? entry.originalPrice),
            formatPrice(entry.newValue ?? entry.newPrice)
          ];

      values.forEach(function (value, index) {
        const cell = document.createElement("td");
        cell.textContent = value ?? "";

        if (index === 4) {
          cell.classList.add(
            "table-warning",
            "cell-draft",
            "fw-bold",
            "font-monospace",
            "text-dark"
          );
        }

        row.appendChild(cell);
      });

      tableBody.appendChild(row);
    });
  }

  function showModalError(message) {
    const errorBanner = document.getElementById("rateReviewError");
    if (!errorBanner) return;

    errorBanner.textContent = message;
    errorBanner.hidden = false;
  }

  function hideModalError() {
    const errorBanner = document.getElementById("rateReviewError");
    if (!errorBanner) return;

    errorBanner.textContent = "";
    errorBanner.hidden = true;
  }

  function showGridFeedback(message, level) {
    const container = document.getElementById("grid-feedback-container");
    if (!container) return;

    container.querySelectorAll(".grid-feedback-slot").forEach(function (slot) {
      const isTarget = slot.dataset.feedbackLevel === level;
      slot.hidden = !isTarget;

      if (isTarget) {
        const text = slot.querySelector(".feedback-card-text");
        if (text) text.textContent = message;
      }
    });
  }

  function getCsrfHeaders() {
    const token = document.querySelector('meta[name="_csrf"]')?.content;
    const header = document.querySelector('meta[name="_csrf_header"]')?.content;

    if (!token || !header) {
      throw new Error(
        "Security token is missing. Refresh the page and try again."
      );
    }

    return { [header]: token };
  }

  // Convert staged frontend changes into backend FareChangeRequest objects.
  function buildDraftPayload(entries) {
    const { table, tenantCode, gridMode, filterValue } = getActiveGridContext();

    if (!table) {
      throw new Error("Fare grid is unavailable.");
    }

    if (gridMode === "ZONAL") {
      if (!tenantCode || !filterValue) {
        throw new Error("Valid Zonal tenant and ticket product context is required.");
      }

      if (entries.length === 0) {
        throw new Error("No active zone cells were found for the pending rate tier changes.");
      }

      return entries.map(function (entry) {
        const originIdentifier = (entry.origin || "").trim();
        const destIdentifier = (entry.destination || "").trim();
        const tierCode = normalizeTierCode(entry.tierCode);
        const newPrice = Number(entry.newValue);

        if (
          !originIdentifier ||
          !destIdentifier ||
          !tierCode ||
          !Number.isFinite(newPrice) ||
          newPrice <= 0 ||
          newPrice > 9999.99
        ) {
          throw new Error("A pending rate tier change contains invalid information.");
        }

        const actionType = entry.actionType === "TIER_CREATE" ? "TIER_CREATE" : "GLOBAL_TIER";

        return {
          tenantCode: tenantCode,
          gridMode: "ZONAL",
          originIdentifier: originIdentifier,
          destIdentifier: destIdentifier,
          productCode: filterValue,
          newPrice: newPrice,
          targetStatus: "ACTIVE",
          actionType: actionType,
          tierCode: tierCode
        };
      });
    }

    const originIdentifier = filterValue;

    if (!tenantCode || gridMode !== "OD" || !originIdentifier) {
      throw new Error("Valid O-D fare grid context is required.");
    }

    return entries.map(function (change) {
      const cell = Array.from(
        table.querySelectorAll("td.fare-cell-container")
      ).find(function (candidate) {
        return candidate.dataset.rowKey + "::" +
          candidate.dataset.colKey === change.cellKey;
      });

      if (!cell) {
        throw new Error("A changed fare cell could not be found.");
      }

      const destIdentifier = cell.dataset.rowKey;
      const productCode = cell.dataset.colKey;
      const newPrice = Number(change.newValue);

      if (
        !destIdentifier ||
        !productCode ||
        cell.dataset.status !== "ACTIVE" ||
        !Number.isFinite(newPrice) ||
        newPrice < 0 ||
        newPrice > 9999.99
      ) {
        throw new Error("A pending fare contains invalid information.");
      }

      return {
        tenantCode: tenantCode,
        gridMode: gridMode,
        originIdentifier: originIdentifier,
        destIdentifier: destIdentifier,
        productCode: productCode,
        newPrice: newPrice,
        targetStatus: "ACTIVE",
        actionType: "INLINE_EDIT",
        tierCode: null
      };
    });
  }

  function openReviewModal(entries) {
    const modalElement = document.getElementById("rateReviewModal");
    if (!modalElement || !window.bootstrap) return;

    renderReviewTable(entries);
    hideModalError();

    const modal = window.bootstrap.Modal.getOrCreateInstance(modalElement);
    modal.show();
  }

  async function submitDrafts() {
    const confirmButton = document.getElementById("confirmRateChangesBtn");
    const draftManager = window.DraftStateManager;

    if (!confirmButton || !draftManager) return;

    const entries = collectReviewEntries(draftManager);

    if (entries.length === 0) {
      showModalError("There are no pending changes to save.");
      return;
    }

    hideModalError();

    confirmButton.disabled = true;

    const originalLabel = confirmButton.innerHTML;
    confirmButton.textContent = "Saving drafts...";

    try {
      const payload = buildDraftPayload(entries);

      const response = await fetch(DRAFT_ENDPOINT, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "Accept": "application/json",
          ...getCsrfHeaders()
        },
        credentials: "same-origin",
        body: JSON.stringify({ changes: payload })
      });

      if (!response.ok) {
        let serverError = "";
        try {
          const errorBody = await response.json();
          serverError = errorBody?.error || "";
        } catch (_ignored) {
          serverError = "";
        }
        throw new Error(
          serverError || ("Draft submission failed (HTTP " + response.status + ").")
        );
      }

      draftManager.discardAll();

      sessionStorage.setItem(
        SAVED_FEEDBACK_KEY,
        "Fare drafts saved and staged for publishing."
      );

      const modalElement = document.getElementById("rateReviewModal");
      if (modalElement && window.bootstrap) {
        window.bootstrap.Modal.getOrCreateInstance(modalElement).hide();
      }

      window.location.reload();

    } catch (error) {
      showModalError(
        error.message || "Unable to save drafts. Please try again."
      );

    } finally {
      confirmButton.disabled = false;
      confirmButton.innerHTML = originalLabel;
    }
  }

  function initializeRateReview() {
    const savedNotice = sessionStorage.getItem(SAVED_FEEDBACK_KEY);
    if (savedNotice) {
      sessionStorage.removeItem(SAVED_FEEDBACK_KEY);
      showGridFeedback(savedNotice, "info");
    }

    const saveButton = document.getElementById("saveChangesBtn");
    const confirmButton = document.getElementById("confirmRateChangesBtn");

    if (saveButton) {
      saveButton.addEventListener("click", function () {
        if (document.querySelector(".fare-inline-input.is-invalid, .rate-tier-price-input.is-invalid")) {
          return;
        }

        const entries = collectReviewEntries(window.DraftStateManager);
        if (entries.length === 0) return;

        openReviewModal(entries);
      });
    }

    if (confirmButton) {
      confirmButton.addEventListener("click", submitDrafts);
    }
  }

  // Initialize once the DOM is ready (skipped when imported in Node unit tests).
  if (typeof document !== "undefined") {
    if (document.readyState === "loading") {
      document.addEventListener("DOMContentLoaded", initializeRateReview);
    } else {
      initializeRateReview();
    }
  }

  if (typeof module !== "undefined" && module.exports) {
    module.exports = {
      collectReviewEntries,
      syncReviewTableHeaders,
      renderReviewTable,
      buildDraftPayload
    };
  }
})();