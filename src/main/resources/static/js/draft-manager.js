/**
 * Visual Draft State Engine & Cell/Tier Revert Controls
 */
(() => {
  'use strict';

  const FEEDBACK_TIMER = 6000;
  const draftMap = new Map();
  const tierDraftMap = new Map();
  let hoveredDraftCell = null;
  let bypassUnloadGuard = false;

  function normalizePrice(value) {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed.toFixed(2) : null;
  }

  function formatCurrency(normalizedValue) {
    return `$${normalizedValue}`;
  }

  function normalizeTierCode(tierCode) {
    return String(tierCode ?? '').trim().toUpperCase();
  }

  function buildCellKey(rowKey, colKey) {
    return `${rowKey}::${colKey}`;
  }

  function getTableContext(cellElement = null) {
    if (typeof document === 'undefined') {
      return { tenant: 'DEFAULT', origin: 'DEFAULT' };
    }

    const table = cellElement?.closest('.fare-matrix-table')
      || document.querySelector('.fare-matrix-table');

    return {
      tenant: table?.dataset.tenant || 'DEFAULT',
      origin: table?.dataset.filterValue || document.getElementById('secondarySelect')?.value || 'DEFAULT'
    };
  }

  function showFeedback(message, level = 'info') {
    if (typeof document === 'undefined') return;
    const container = document.getElementById('grid-feedback-container');
    if (!container) return;

    container.querySelectorAll('.grid-feedback-slot').forEach((slot) => {
      const isTarget = slot.dataset.feedbackLevel === level;
      slot.hidden = !isTarget;

      if (isTarget) {
        const textEl = slot.querySelector('.feedback-card-text');
        if (textEl) {
          textEl.textContent = message;
        }
      }
    });

    clearTimeout(container._hideTimer);
    container._hideTimer = setTimeout(() => {
      container.querySelectorAll('.grid-feedback-slot').forEach((slot) => {
        slot.hidden = true;
      });
    }, FEEDBACK_TIMER);
  }

  function findCellElement(rowKey, colKey) {
    if (typeof document === 'undefined') return null;
    const cells = document.querySelectorAll('td.fare-cell-container');
    for (const cell of cells) {
      if (cell.dataset.rowKey === rowKey && cell.dataset.colKey === colKey) {
        return cell;
      }
    }
    return null;
  }

  function findTierInputElement(tierCode) {
    if (typeof document === 'undefined') return null;
    const normalized = normalizeTierCode(tierCode);
    if (!normalized) return null;

    const inputs = document.querySelectorAll('.rate-tier-price-input');
    for (const input of inputs) {
      const row = input.closest('tr');
      const candidateCode = normalizeTierCode(
        input.dataset.tierCode
        || row?.dataset.tierCode
        || row?.querySelector('input[name="tierCode"]')?.value
      );
      if (candidateCode === normalized) {
        return input;
      }
    }
    return null;
  }

  function findTierMatrixCells(tierCode) {
    if (typeof document === 'undefined') return [];
    const normalized = normalizeTierCode(tierCode);
    if (!normalized) return [];

    return Array.from(document.querySelectorAll('td.fare-cell-container[data-tier-code]'))
      .filter((cell) => normalizeTierCode(cell.dataset.tierCode) === normalized);
  }

  function applyDraftVisuals(cell, entry) {
    if (!cell) return;

    cell.dataset.value = entry.newValue;
    cell.classList.add('table-warning', 'cell-draft');

    const valueSpan = cell.querySelector('.fare-cell-value');
    if (valueSpan) {
      valueSpan.textContent = formatCurrency(entry.newValue);
    }

    let revertBtn = cell.querySelector('.fare-cell-revert-btn');
    if (!revertBtn) {
      revertBtn = document.createElement('button');
      revertBtn.type = 'button';
      revertBtn.className = 'btn btn-link btn-sm p-0 fare-cell-revert-btn';
      revertBtn.innerHTML = '<i class="bi bi-arrow-counterclockwise"></i>';

      revertBtn.addEventListener('mousedown', (event) => {
        event.preventDefault();
        event.stopPropagation();
      });

      revertBtn.addEventListener('click', (event) => {
        event.preventDefault();
        event.stopPropagation();
        revertCell(entry.rowKey, entry.colKey);
      });

      cell.appendChild(revertBtn);
    }

    revertBtn.title = `Revert to ${formatCurrency(entry.originalValue)}`;
  }

  function restoreCellBaselineDOM(cell, originalValue) {
    if (!cell) return;

    const input = cell.querySelector('.fare-inline-input');
    const feedbackEl = cell.querySelector('.fare-cell-feedback');
    const revertBtn = cell.querySelector('.fare-cell-revert-btn');
    const valueSpan = cell.querySelector('.fare-cell-value');

    if (input) input.remove();
    if (feedbackEl) feedbackEl.remove();
    if (revertBtn) revertBtn.remove();

    cell.classList.remove('table-warning', 'cell-draft', 'has-error', 'is-editing');
    cell.dataset.value = originalValue;

    if (valueSpan) {
      valueSpan.textContent = formatCurrency(originalValue);
      valueSpan.hidden = false;
    }
  }

  function applyTierDraftVisuals(entry, inputElement = null) {
    const input = inputElement || findTierInputElement(entry.tierCode);
    if (input) {
      input.value = entry.newValue;
      input.dataset.value = entry.newValue;
      input.classList.remove('is-invalid');

      const row = input.closest('tr');
      const updateCell = input.closest('td');
      if (row) {
        row.classList.add('tier-row-draft');
      }
      if (updateCell) {
        updateCell.classList.add('table-warning', 'cell-draft');
        updateCell.classList.remove('has-error');
      }

      const container = input.closest('.input-group') || updateCell;
      if (container) {
        let revertBtn = container.querySelector('.rate-tier-revert-btn');
        if (!revertBtn) {
          revertBtn = document.createElement('button');
          revertBtn.type = 'button';
          revertBtn.className = 'btn btn-outline-secondary btn-sm rate-tier-revert-btn';
          revertBtn.innerHTML = '<i class="bi bi-arrow-counterclockwise"></i>';

          revertBtn.addEventListener('mousedown', (event) => {
            event.preventDefault();
            event.stopPropagation();
          });

          revertBtn.addEventListener('click', (event) => {
            event.preventDefault();
            event.stopPropagation();
            revertTier(entry.tierCode);
          });

          container.appendChild(revertBtn);
        }

        revertBtn.title = `Revert to ${formatCurrency(entry.originalValue)}`;
        revertBtn.setAttribute('aria-label', `Revert ${entry.displayName} to ${formatCurrency(entry.originalValue)}`);
      }
    }

    findTierMatrixCells(entry.tierCode).forEach((cell) => {
      cell.dataset.value = entry.newValue;
      cell.classList.add('table-warning', 'cell-draft');

      const valueSpan = cell.querySelector('.fare-cell-value');
      if (valueSpan) {
        valueSpan.textContent = formatCurrency(entry.newValue);
      }
    });
  }

  function restoreTierBaselineDOM(tierCode, originalValue, inputElement = null) {
    const input = inputElement || findTierInputElement(tierCode);
    if (input) {
      input.value = originalValue;
      input.dataset.value = originalValue;
      input.classList.remove('is-invalid');

      const row = input.closest('tr');
      const updateCell = input.closest('td');
      const feedbackEl = updateCell?.querySelector('.rate-tier-input-feedback');
      const revertBtn = updateCell?.querySelector('.rate-tier-revert-btn');

      if (feedbackEl) {
        feedbackEl.textContent = '';
        feedbackEl.hidden = true;
      }
      if (revertBtn) {
        revertBtn.remove();
      }
      if (updateCell) {
        updateCell.classList.remove('table-warning', 'cell-draft', 'has-error');
      }
      if (row) {
        row.classList.remove('tier-row-draft');
      }

      if (document.querySelector('.rate-tier-price-input.is-invalid') === null) {
        const modalFeedback = document.getElementById('rateTierModalFeedback');
        if (modalFeedback) {
          modalFeedback.hidden = true;
        }
      }
    }

    findTierMatrixCells(tierCode).forEach((cell) => {
      const baselinePrice = normalizePrice(cell.dataset.originalPrice) || originalValue;
      cell.dataset.value = baselinePrice;
      cell.classList.remove('table-warning', 'cell-draft', 'has-error', 'is-editing');

      const valueSpan = cell.querySelector('.fare-cell-value');
      if (valueSpan) {
        valueSpan.textContent = formatCurrency(baselinePrice);
      }
    });
  }

  function syncToolbarState() {
    if (typeof document === 'undefined') return;

    const count = getDraftCount();
    const hasDrafts = count > 0;
    const hasInvalidGridInput = document.querySelector('.fare-inline-input.is-invalid') !== null;
    const hasInvalidTierInput = document.querySelector('.rate-tier-price-input.is-invalid') !== null;
    const hasInvalidInput = hasInvalidGridInput || hasInvalidTierInput;

    const counterBadge = document.getElementById('changesCounter');
    const discardBtn = document.getElementById('discardDraftsBtn');
    const saveBtn = document.getElementById('saveChangesBtn');

    if (counterBadge) {
      counterBadge.textContent = String(count);
    }
    if (discardBtn) {
      discardBtn.disabled = !hasDrafts;
    }
    if (saveBtn) {
      saveBtn.disabled = !hasDrafts || hasInvalidInput;
    }

    const modalCounterBadge = document.getElementById('modalChangesCounter');
    if (modalCounterBadge) {
      modalCounterBadge.textContent = String(count);
    }
  }

  /**
   * Stages a rate change on the active O-D grid, or removes the draft if edited back to originalValue.
   */
  function stageChange({ rowKey, colKey, originalValue, newValue, cellElement = null } = {}) {
    if (!rowKey || !colKey) return false;

    const normalizedOriginal = normalizePrice(originalValue);
    const normalizedNew = normalizePrice(newValue);
    if (normalizedOriginal === null || normalizedNew === null) return false;

    const cellKey = buildCellKey(rowKey, colKey);
    const cell = cellElement || findCellElement(rowKey, colKey);

    // False-mutation guard: if value matches baseline, remove from drafts
    if (normalizedOriginal === normalizedNew) {
      if (draftMap.has(cellKey)) {
        draftMap.delete(cellKey);
        restoreCellBaselineDOM(cell, normalizedOriginal);
        syncToolbarState();
      }
      return false;
    }

    const { tenant, origin } = getTableContext(cell);
    const entry = {
      cellKey,
      tenant,
      origin,
      destination: String(rowKey),
      product: String(colKey),
      rowKey: String(rowKey),
      colKey: String(colKey),
      originalValue: normalizedOriginal,
      newValue: normalizedNew
    };

    draftMap.set(cellKey, entry);
    applyDraftVisuals(cell, entry);
    syncToolbarState();
    return true;
  }

  /**
   * Stages a rate tier price update in Zonal mode, or removes the draft if edited back to originalValue.
   */
  function stageTierChange({
    tierCode,
    displayName,
    originalValue,
    newValue,
    affectedCount,
    inputElement = null
  } = {}) {
    const normalizedTierCode = normalizeTierCode(tierCode);
    if (!normalizedTierCode) return false;

    const normalizedOriginal = normalizePrice(originalValue);
    const normalizedNew = normalizePrice(newValue);
    if (normalizedOriginal === null || normalizedNew === null) return false;

    const input = inputElement || findTierInputElement(normalizedTierCode);

    // False-mutation guard: if value matches baseline, remove from tier drafts
    if (normalizedOriginal === normalizedNew) {
      if (tierDraftMap.has(normalizedTierCode)) {
        tierDraftMap.delete(normalizedTierCode);
        restoreTierBaselineDOM(normalizedTierCode, normalizedOriginal, input);
        syncToolbarState();
      }
      return false;
    }

    const { tenant, origin: product } = getTableContext();
    const row = input?.closest('tr');
    const resolvedDisplayName = String(
      displayName
      || input?.dataset.tierName
      || row?.querySelector('.tier-color-cell')?.textContent?.trim()
      || normalizedTierCode
    );
    const parsedAffectedCount = Number(affectedCount ?? input?.dataset.affectedCount);
    const resolvedAffectedCount = Number.isFinite(parsedAffectedCount)
      ? parsedAffectedCount
      : findTierMatrixCells(normalizedTierCode).length;

    const entry = {
      tierCode: normalizedTierCode,
      displayName: resolvedDisplayName,
      tenant,
      product,
      affectedCount: resolvedAffectedCount,
      originalValue: normalizedOriginal,
      newValue: normalizedNew
    };

    tierDraftMap.set(normalizedTierCode, entry);
    applyTierDraftVisuals(entry, input);
    syncToolbarState();
    return true;
  }

  /**
   * Reverts a single drafted O-D cell back to its baseline price.
   * Accepts either (rowKey, colKey) or "rowKey::colKey".
   */
  function revertCell(keyOrRow, colKey) {
    const cellKey = colKey !== undefined ? buildCellKey(keyOrRow, colKey) : String(keyOrRow ?? '');
    const entry = draftMap.get(cellKey);
    if (!entry) return false;

    const cell = findCellElement(entry.rowKey, entry.colKey);
    restoreCellBaselineDOM(cell, entry.originalValue);

    if (hoveredDraftCell === cell) {
      hoveredDraftCell = null;
    }

    draftMap.delete(cellKey);
    syncToolbarState();
    return true;
  }

  /**
   * Reverts a single drafted Zonal rate tier back to its baseline price.
   */
  function revertTier(tierCode) {
    const normalizedTierCode = normalizeTierCode(tierCode);
    const entry = tierDraftMap.get(normalizedTierCode);
    if (!entry) return false;

    restoreTierBaselineDOM(normalizedTierCode, entry.originalValue);
    tierDraftMap.delete(normalizedTierCode);
    syncToolbarState();
    return true;
  }

  /**
   * Discards all pending O-D and Zonal tier drafts and restores baseline DOM values.
   */
  function discardAll() {
    if (getDraftCount() === 0) {
      showFeedback('No Changes to Discard: There are currently no pending edits on the grid.', 'info');
      return false;
    }

    draftMap.forEach((entry) => {
      const cell = findCellElement(entry.rowKey, entry.colKey);
      restoreCellBaselineDOM(cell, entry.originalValue);
    });

    tierDraftMap.forEach((entry) => {
      restoreTierBaselineDOM(entry.tierCode, entry.originalValue);
    });

    hoveredDraftCell = null;
    draftMap.clear();
    tierDraftMap.clear();
    syncToolbarState();
    showFeedback('Drafts Discarded: All pending rate edits have been reverted to baseline.', 'info');
    return true;
  }

  function getPendingChanges() {
    return Array.from(draftMap.values()).map(({ rowKey, colKey, ...publicEntry }) => publicEntry);
  }

  function getPendingTierChanges() {
    return Array.from(tierDraftMap.values()).map((entry) => ({ ...entry }));
  }

  function getTierDraftCount() {
    return tierDraftMap.size;
  }

  function getDraftCount() {
    return draftMap.size + tierDraftMap.size;
  }

  function isDirty() {
    return getDraftCount() > 0;
  }

  /**
   * Intercepts context switches (#globalTenantSelect in navbar.html, #secondarySelect and #pricingDateInput in fare.html)
   * without requiring HTML edits to fragments/navbar.html.
   */
  function bindContextSwitchGuards() {
    ['globalTenantSelect', 'secondarySelect', 'productSelect', 'pricingDateInput'].forEach((selectId) => {
      const selectEl = document.getElementById(selectId);
      if (!selectEl) return;

      const initialValue = selectEl.value;
      selectEl.onchange = null;
      selectEl.removeAttribute('onchange');

      selectEl.addEventListener('change', () => {
        if (isDirty()) {
          const confirmed = window.confirm(
            'You have unsaved rate changes on this grid. Switching will discard your pending drafts. Continue?'
          );
          if (!confirmed) {
            selectEl.value = initialValue;
            return;
          }
          bypassUnloadGuard = true;
        }
        selectEl.form?.submit();
      });
    });

    window.addEventListener('beforeunload', (event) => {
      if (isDirty() && !bypassUnloadGuard) {
        event.preventDefault();
        event.returnValue = '';
      }
    });
  }

  function initDraftManager() {
    const discardBtn = document.getElementById('discardDraftsBtn');
    if (discardBtn) {
      discardBtn.addEventListener('click', () => {
        discardAll();
      });
    }

    document.addEventListener('mouseover', (event) => {
      const draftedCell = event.target.closest('td.fare-cell-container.cell-draft');
      hoveredDraftCell = draftedCell || null;
    });

    document.addEventListener('keydown', (event) => {
      if (event.key !== 'Escape') return;

      const activeTag = document.activeElement?.tagName;
      if (activeTag === 'INPUT' || activeTag === 'SELECT' || activeTag === 'TEXTAREA') {
        return;
      }

      if (hoveredDraftCell && hoveredDraftCell.classList.contains('cell-draft')) {
        event.preventDefault();
        revertCell(hoveredDraftCell.dataset.rowKey, hoveredDraftCell.dataset.colKey);
      }
    });

    bindContextSwitchGuards();
    syncToolbarState();
  }

  const DraftStateManager = {
    buildCellKey,
    stageChange,
    stageCellChange: (rowKey, colKey, originalValue, newValue) =>
      stageChange({ rowKey, colKey, originalValue, newValue }),
    revertCell,
    revertChange: revertCell,
    stageTierChange,
    revertTier,
    discardAll,
    getPendingChanges,
    getDrafts: getPendingChanges,
    getPendingTierChanges,
    getTierDraftCount,
    getDraftCount,
    isDirty,
    syncToolbarState
  };

  if (typeof window !== 'undefined') {
    window.DraftStateManager = DraftStateManager;
  }

  if (typeof module !== 'undefined' && module.exports) {
    module.exports = DraftStateManager;
  }

  if (typeof document !== 'undefined') {
    if (document.readyState === 'loading') {
      document.addEventListener('DOMContentLoaded', initDraftManager);
    } else {
      initDraftManager();
    }
  }
})();