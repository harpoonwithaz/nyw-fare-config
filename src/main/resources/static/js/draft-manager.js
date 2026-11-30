/**
 * Visual Draft State Engine & Cell/Tier Revert Controls
 */
(() => {
  'use strict';

  const FEEDBACK_TIMER = 6000;
  const draftMap = new Map();
  const tierDraftMap = new Map();
  const createdTierMap = new Map();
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

  function normalizeZoneKey(key) {
    return String(key ?? '')
      .trim()
      .toUpperCase()
      .replace(/^ZONE[\s_-]+/, '');
  }

  function formatTierDisplayName(tierCode) {
    const normalized = normalizeTierCode(tierCode);
    if (!normalized) return '';
    return `Tier ${normalized.replace(/^TIER_/, '')}`;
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
    const rawRow = String(rowKey ?? '').trim();
    const rawCol = String(colKey ?? '').trim();
    if (!rawRow || !rawCol) return null;

    const cells = document.querySelectorAll('td.fare-cell-container');
    for (const cell of cells) {
      if (cell.dataset.rowKey === rawRow && cell.dataset.colKey === rawCol) {
        return cell;
      }
    }

    const normRow = normalizeZoneKey(rawRow);
    const normCol = normalizeZoneKey(rawCol);
    for (const cell of cells) {
      if (
        normalizeZoneKey(cell.dataset.rowKey) === normRow
        && normalizeZoneKey(cell.dataset.colKey) === normCol
      ) {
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

  function getCellValueElement(cell) {
    if (!cell) return null;
    const valueSpan = cell.querySelector('.fare-cell-value')
      || cell.querySelector('span.font-monospace')
      || cell.querySelector('span:not(.fare-cell-staged-dot)');
    if (valueSpan) {
      valueSpan.classList.add('fare-cell-value');
    }
    return valueSpan;
  }

  function refreshExistingTierCellCounts() {
    if (typeof document === 'undefined') return;
    const modal = document.getElementById('rateTierManagerModal');

    if (modal) {
      modal.querySelectorAll('tbody tr[data-tier-code]').forEach((row) => {
        const code = normalizeTierCode(row.dataset.tierCode);
        if (!code || createdTierMap.has(code)) return;

        const count = findTierMatrixCells(code).length;
        const badge = row.querySelector('.badge.rounded-pill');
        if (badge) {
          badge.textContent = count === 1 ? '1 cell' : `${count} cells`;
        }
        const input = row.querySelector('.rate-tier-price-input');
        if (input) {
          input.dataset.affectedCount = String(count);
        }
        const existingDraft = tierDraftMap.get(code);
        if (existingDraft) {
          if (count === 0) {
            tierDraftMap.delete(code);
            restoreTierBaselineDOM(code, existingDraft.originalValue, input);
          } else {
            existingDraft.affectedCount = count;
          }
        }
      });
    }

    if (document.querySelectorAll('td.fare-cell-container[data-tier-code]').length > 0) {
      Array.from(tierDraftMap.entries()).forEach(([code, existingDraft]) => {
        if (findTierMatrixCells(code).length === 0) {
          tierDraftMap.delete(code);
          restoreTierBaselineDOM(code, existingDraft.originalValue);
        }
      });
    }
  }

  function applyDraftVisuals(cell, entry) {
    if (!cell) return;

    cell.dataset.value = entry.newValue;
    cell.classList.add('table-warning', 'cell-draft');

    const valueSpan = getCellValueElement(cell);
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
    const valueSpan = getCellValueElement(cell);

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

      const valueSpan = getCellValueElement(cell);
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

      const valueSpan = getCellValueElement(cell);
      if (valueSpan) {
        valueSpan.textContent = formatCurrency(baselinePrice);
      }
    });
  }

  function renderCreatedTierRow(entry) {
    if (typeof document === 'undefined') return null;
    const modal = document.getElementById('rateTierManagerModal');
    const tbody = modal?.querySelector('.rate-tier-table tbody');
    if (!tbody) return null;

    let row = Array.from(tbody.querySelectorAll('tr[data-tier-code]'))
      .find((candidate) => normalizeTierCode(candidate.dataset.tierCode) === entry.tierCode) || null;

    const countLabel = entry.assignments.length === 1
      ? '1 cell'
      : `${entry.assignments.length} cells`;

    if (!row) {
      row = document.createElement('tr');
      row.dataset.tierCode = entry.tierCode;
      row.className = 'tier-row-draft tier-row-created';

      const nameCell = document.createElement('td');
      nameCell.className = 'tier-color-cell fw-semibold text-dark';
      nameCell.dataset.tierCode = entry.tierCode;
      nameCell.textContent = entry.displayName;

      const countCell = document.createElement('td');
      countCell.className = 'text-center text-nowrap';
      const countBadge = document.createElement('span');
      countBadge.className = 'badge rounded-pill bg-secondary-subtle text-secondary border border-secondary-subtle';
      countBadge.textContent = countLabel;
      countCell.appendChild(countBadge);

      const baseCell = document.createElement('td');
      baseCell.className = 'rate-tier-rate-cell ps-3';
      const newBadge = document.createElement('span');
      newBadge.className = 'badge bg-warning-subtle text-warning-emphasis border border-warning-subtle';
      newBadge.textContent = 'New';
      baseCell.appendChild(newBadge);

      const updateCell = document.createElement('td');
      updateCell.className = 'rate-tier-update-cell table-warning cell-draft';

      const wrapper = document.createElement('div');
      wrapper.className = 'd-flex flex-column align-items-end';

      const inputGroup = document.createElement('div');
      inputGroup.className = 'input-group input-group-sm';
      inputGroup.style.maxWidth = '190px';

      const prefix = document.createElement('span');
      prefix.className = 'input-group-text font-monospace';
      prefix.textContent = '$';

      const input = document.createElement('input');
      input.type = 'number';
      input.step = '0.01';
      input.inputMode = 'decimal';
      input.className = 'form-control font-monospace fw-bold text-end rate-tier-price-input';
      input.value = entry.newValue;
      input.dataset.tierCode = entry.tierCode;
      input.dataset.tierName = entry.displayName;
      input.dataset.originalPrice = entry.newValue;
      input.dataset.value = entry.newValue;
      input.dataset.affectedCount = String(entry.assignments.length);
      input.setAttribute('aria-label', `Draft rate for ${entry.displayName}`);

      const revertBtn = document.createElement('button');
      revertBtn.type = 'button';
      revertBtn.className = 'btn btn-outline-secondary btn-sm rate-tier-revert-btn';
      revertBtn.innerHTML = '<i class="bi bi-arrow-counterclockwise"></i>';
      revertBtn.title = `Remove ${entry.displayName}`;
      revertBtn.setAttribute('aria-label', `Remove ${entry.displayName}`);

      revertBtn.addEventListener('mousedown', (event) => {
        event.preventDefault();
        event.stopPropagation();
      });

      revertBtn.addEventListener('click', (event) => {
        event.preventDefault();
        event.stopPropagation();
        revertCreatedTier(entry.tierCode);
      });

      const feedbackEl = document.createElement('span');
      feedbackEl.className = 'fare-cell-feedback rate-tier-input-feedback';
      feedbackEl.hidden = true;

      inputGroup.appendChild(prefix);
      inputGroup.appendChild(input);
      inputGroup.appendChild(revertBtn);
      wrapper.appendChild(inputGroup);
      wrapper.appendChild(feedbackEl);
      updateCell.appendChild(wrapper);

      row.appendChild(nameCell);
      row.appendChild(countCell);
      row.appendChild(baseCell);
      row.appendChild(updateCell);
      tbody.appendChild(row);
    } else {
      const countBadge = row.querySelector('.badge.rounded-pill');
      if (countBadge) {
        countBadge.textContent = countLabel;
      }
      const input = row.querySelector('.rate-tier-price-input');
      if (input) {
        input.value = entry.newValue;
        input.dataset.value = entry.newValue;
        input.dataset.originalPrice = entry.newValue;
        input.dataset.affectedCount = String(entry.assignments.length);
        input.classList.remove('is-invalid');
      }
      const updateCell = row.querySelector('.rate-tier-update-cell');
      if (updateCell) {
        updateCell.classList.add('table-warning', 'cell-draft');
        updateCell.classList.remove('has-error');
      }
    }

    if (typeof window !== 'undefined' && typeof window.applyTierColors === 'function') {
      window.applyTierColors(row);
    }

    return row;
  }

  function removeCreatedTierRow(tierCode) {
    if (typeof document === 'undefined') return;
    const modal = document.getElementById('rateTierManagerModal');
    if (!modal) return;

    modal.querySelectorAll('tbody tr[data-tier-code]').forEach((row) => {
      if (normalizeTierCode(row.dataset.tierCode) === tierCode) {
        row.remove();
      }
    });

    const targetSelect = document.getElementById('newTierTargetSelect');
    if (targetSelect) {
      Array.from(targetSelect.options).forEach((opt) => {
        if (normalizeTierCode(opt.value) === tierCode) {
          opt.remove();
        }
      });
      if (!targetSelect.value) {
        targetSelect.value = '__NEW__';
      }
    }

    if (document.querySelector('.rate-tier-price-input.is-invalid') === null) {
      const modalFeedback = document.getElementById('rateTierModalFeedback');
      if (modalFeedback) {
        modalFeedback.hidden = true;
      }
    }
  }

  function restoreCellFromCreatedTier(assignment) {
    const cell = findCellElement(assignment.rowKey, assignment.colKey);
    if (!cell) return;

    const prevTier = normalizeTierCode(assignment.previousTierCode);
    if (prevTier) {
      cell.dataset.tierCode = prevTier;
      cell.title = formatTierDisplayName(prevTier);
    } else {
      delete cell.dataset.tierCode;
      cell.removeAttribute('title');
    }

    const activeTierDraft = prevTier ? tierDraftMap.get(prevTier) : null;
    const valueSpan = getCellValueElement(cell);
    if (activeTierDraft) {
      cell.dataset.value = activeTierDraft.newValue;
      cell.classList.add('table-warning', 'cell-draft');
      if (valueSpan) {
        valueSpan.textContent = formatCurrency(activeTierDraft.newValue);
      }
    } else {
      const baselinePrice = normalizePrice(cell.dataset.originalPrice) || assignment.originalValue;
      cell.dataset.value = baselinePrice;
      cell.classList.remove('table-warning', 'cell-draft', 'has-error', 'is-editing');
      if (valueSpan) {
        valueSpan.textContent = formatCurrency(baselinePrice);
      }
    }

    if (typeof window !== 'undefined' && typeof window.applyTierColors === 'function') {
      window.applyTierColors(cell.parentElement || cell);
    }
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
   * Stages a rate tier price update in Zonal mode (or updates an in-memory created tier's price).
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

    const normalizedNew = normalizePrice(newValue);
    if (normalizedNew === null) return false;

    if (createdTierMap.has(normalizedTierCode)) {
      if (Number(normalizedNew) <= 0) return false;
      const createdEntry = createdTierMap.get(normalizedTierCode);
      createdEntry.newValue = normalizedNew;

      createdEntry.assignments.forEach((assignment) => {
        const cell = findCellElement(assignment.rowKey, assignment.colKey);
        if (cell) {
          cell.dataset.value = normalizedNew;
          const valueSpan = getCellValueElement(cell);
          if (valueSpan) {
            valueSpan.textContent = formatCurrency(normalizedNew);
          }
        }
      });

      renderCreatedTierRow(createdEntry);
      syncToolbarState();
      return true;
    }

    const normalizedOriginal = normalizePrice(originalValue);
    if (normalizedOriginal === null) return false;

    const input = inputElement || findTierInputElement(normalizedTierCode);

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
   * Creates a new Zonal rate tier in client memory and assigns one or more zone pairs to it.
   */
  function stageCreatedTier({ tierCode, displayName, newValue, pairs } = {}) {
    const normalizedTierCode = normalizeTierCode(tierCode);
    const normalizedNew = normalizePrice(newValue);
    if (!normalizedTierCode || normalizedNew === null || Number(normalizedNew) <= 0) {
      return false;
    }
    if (!Array.isArray(pairs) || pairs.length === 0) {
      return false;
    }

    const uniquePairs = [];
    const seenKeys = new Set();
    for (const pair of pairs) {
      if (!pair || !pair.rowKey || !pair.colKey) continue;
      const matchedCell = findCellElement(pair.rowKey, pair.colKey);
      const resolvedRowKey = matchedCell?.dataset.rowKey || String(pair.rowKey).trim();
      const resolvedColKey = matchedCell?.dataset.colKey || String(pair.colKey).trim();
      const cellKey = buildCellKey(resolvedRowKey, resolvedColKey);
      if (seenKeys.has(cellKey)) continue;
      seenKeys.add(cellKey);
      uniquePairs.push({
        cellKey,
        rowKey: resolvedRowKey,
        colKey: resolvedColKey,
        cell: matchedCell
      });
    }

    if (uniquePairs.length === 0) {
      return false;
    }

    const { tenant, origin: product } = getTableContext();
    const resolvedDisplayName = String(displayName || formatTierDisplayName(normalizedTierCode)).trim();
    const entry = createdTierMap.get(normalizedTierCode) || {
      tierCode: normalizedTierCode,
      displayName: resolvedDisplayName,
      tenant,
      product,
      newValue: normalizedNew,
      assignments: []
    };

    entry.displayName = resolvedDisplayName;
    entry.newValue = normalizedNew;

    for (const pair of uniquePairs) {
      // Detach cell from any other newly created tier in this session first
      createdTierMap.forEach((otherEntry, otherCode) => {
        if (otherCode === normalizedTierCode) return;
        const idx = otherEntry.assignments.findIndex((a) => a.cellKey === pair.cellKey);
        if (idx !== -1) {
          otherEntry.assignments.splice(idx, 1);
          if (otherEntry.assignments.length === 0) {
            createdTierMap.delete(otherCode);
            removeCreatedTierRow(otherCode);
          } else {
            renderCreatedTierRow(otherEntry);
          }
        }
      });

      const cell = pair.cell || findCellElement(pair.rowKey, pair.colKey);
      let existingAssignment = entry.assignments.find((a) => a.cellKey === pair.cellKey);

      if (!existingAssignment) {
        const baselineTierCode = cell
          ? normalizeTierCode(cell.dataset.baselineTierCode || cell.dataset.tierCode)
          : '';
        if (cell && baselineTierCode && !cell.dataset.baselineTierCode) {
          cell.dataset.baselineTierCode = baselineTierCode;
        }
        const originalValue = normalizePrice(cell?.dataset.originalPrice) || normalizedNew;

        existingAssignment = {
          cellKey: pair.cellKey,
          rowKey: pair.rowKey,
          colKey: pair.colKey,
          originalValue,
          previousTierCode: baselineTierCode
        };
        entry.assignments.push(existingAssignment);
      }

      if (cell) {
        cell.dataset.value = normalizedNew;
        cell.dataset.tierCode = normalizedTierCode;
        cell.title = resolvedDisplayName;
        cell.classList.add('table-warning', 'cell-draft');

        const valueSpan = getCellValueElement(cell);
        if (valueSpan) {
          valueSpan.textContent = formatCurrency(normalizedNew);
        }

        if (typeof window !== 'undefined' && typeof window.applyTierColors === 'function') {
          window.applyTierColors(cell.parentElement || cell);
        }
      }
    }

    // Keep all cells assigned to this created tier synchronized to its latest price
    entry.assignments.forEach((assignment) => {
      const cell = findCellElement(assignment.rowKey, assignment.colKey);
      if (cell) {
        cell.dataset.value = normalizedNew;
        const valueSpan = getCellValueElement(cell);
        if (valueSpan) {
          valueSpan.textContent = formatCurrency(normalizedNew);
        }
      }
    });

    createdTierMap.set(normalizedTierCode, entry);
    renderCreatedTierRow(entry);
    refreshExistingTierCellCounts();
    syncToolbarState();
    return true;
  }

  /**
   * Reverts a single drafted O-D cell back to its baseline price.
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
   * Reverts a single drafted Zonal rate tier (or removes a newly created tier).
   */
  function revertTier(tierCode) {
    const normalizedTierCode = normalizeTierCode(tierCode);
    if (createdTierMap.has(normalizedTierCode)) {
      return revertCreatedTier(normalizedTierCode);
    }

    const entry = tierDraftMap.get(normalizedTierCode);
    if (!entry) return false;

    restoreTierBaselineDOM(normalizedTierCode, entry.originalValue);
    tierDraftMap.delete(normalizedTierCode);
    syncToolbarState();
    return true;
  }

  /**
   * Removes an unpersisted created tier and restores all its assigned matrix cells.
   */
  function revertCreatedTier(tierCode) {
    const normalizedTierCode = normalizeTierCode(tierCode);
    const entry = createdTierMap.get(normalizedTierCode);
    if (!entry) return false;

    entry.assignments.forEach((assignment) => {
      restoreCellFromCreatedTier(assignment);
    });

    createdTierMap.delete(normalizedTierCode);
    removeCreatedTierRow(normalizedTierCode);
    refreshExistingTierCellCounts();
    syncToolbarState();
    return true;
  }

  /**
   * Discards all pending O-D, Zonal tier, and newly created tier drafts.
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

    createdTierMap.forEach((entry, tierCode) => {
      entry.assignments.forEach((assignment) => {
        restoreCellFromCreatedTier(assignment);
      });
      removeCreatedTierRow(tierCode);
    });

    tierDraftMap.forEach((entry) => {
      restoreTierBaselineDOM(entry.tierCode, entry.originalValue);
    });

    hoveredDraftCell = null;
    draftMap.clear();
    tierDraftMap.clear();
    createdTierMap.clear();
    refreshExistingTierCellCounts();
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

  function getPendingCreatedTiers() {
    return Array.from(createdTierMap.values()).map((entry) => ({
      ...entry,
      assignments: entry.assignments.map((assignment) => ({ ...assignment }))
    }));
  }

  function getTierDraftCount() {
    return tierDraftMap.size;
  }

  function getCreatedTierCount() {
    return createdTierMap.size;
  }

  function hasCreatedTier(tierCode) {
    return createdTierMap.has(normalizeTierCode(tierCode));
  }

  function getDraftCount() {
    return draftMap.size + tierDraftMap.size + createdTierMap.size;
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
    stageCreatedTier,
    revertCreatedTier,
    hasCreatedTier,
    discardAll,
    getPendingChanges,
    getDrafts: getPendingChanges,
    getPendingTierChanges,
    getPendingCreatedTiers,
    getTierDraftCount,
    getCreatedTierCount,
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