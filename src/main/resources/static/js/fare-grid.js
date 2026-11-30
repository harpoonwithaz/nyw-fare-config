/**
 * O-D Mode Direct Inline Rate Editing & Zonal Rate Tier Draft Editor
 */
(() => {
  'use strict';

  // Strict US currency validation: positive numbers with up to 2 decimal places
  const CURRENCY_REGEX = /^\d+(\.\d{1,2})?$/;
  // Partial input pattern allowed while actively typing (e.g., "14." before typing cents)
  const PARTIAL_INPUT_REGEX = /^\d*\.?\d{0,2}$/;
  const MAX_FARE_AMOUNT = 9999.99;

  const ALLOWED_CONTROL_KEYS = new Set([
    'Backspace', 'Delete', 'Tab', 'Escape', 'Enter',
    'ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown', 'Home', 'End'
  ]);

  const FEEDBACK_TIMER = 10000; // 10 Seconds

  /**
   * Formats a numeric value to a two-decimal string (e.g., "14.00")
   */
  function normalizePrice(value) {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed.toFixed(2) : null;
  }

  /**
   * Formats a normalized price string as US Currency (e.g., "$14.00")
   */
  function formatCurrencyDisplay(normalizedValue) {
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

  /**
   * Returns { valid: boolean, reason?: string, normalized?: string }
   */
  function validateFareInput(rawString, badInputFlag = false) {
    if (badInputFlag) {
      return { valid: false, reason: 'Enter a valid positive amount (e.g., 14.00).' };
    }

    const trimmed = String(rawString ?? '').trim();
    if (trimmed === '') {
      return { valid: false, reason: 'Fare cannot be blank.' };
    }

    if (!CURRENCY_REGEX.test(trimmed)) {
      return { valid: false, reason: 'Use positive dollars and cents (max 2 decimals).' };
    }

    const numericValue = Number(trimmed);
    if (!Number.isFinite(numericValue) || numericValue < 0) {
      return { valid: false, reason: 'Fare must be $0.00 or greater.' };
    }

    if (numericValue > MAX_FARE_AMOUNT) {
      return { valid: false, reason: `Fare cannot exceed $${MAX_FARE_AMOUNT.toFixed(2)}.` };
    }

    return {
      valid: true,
      normalized: numericValue.toFixed(2)
    };
  }

  /**
   * Validates rate tier modal inputs (strictly > $0.00, max $9999.99, up to 2 decimals)
   */
  function validateTierPriceInput(rawString, badInputFlag = false) {
    const result = validateFareInput(rawString, badInputFlag);
    if (!result.valid) {
      return result;
    }
    if (Number(result.normalized) <= 0) {
      return { valid: false, reason: 'Tier price must be greater than $0.00.' };
    }
    return result;
  }

  if (typeof module !== 'undefined' && module.exports) {
    module.exports = { validateFareInput, validateTierPriceInput };
  }

  /**
   * Hides all client-side grid feedback cards
   */
  function hideGridFeedback() {
    const container = document.getElementById('grid-feedback-container');
    if (!container) return;

    clearTimeout(container._hideTimer);
    container.querySelectorAll('.grid-feedback-slot').forEach((slot) => {
      slot.hidden = true;
    });
  }

  /**
   * Toggles the matching feedback card fragment (info, warning, or danger) and sets its message text
   */
  function showGridFeedback(message, level = 'warning') {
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
    container._hideTimer = setTimeout(hideGridFeedback, FEEDBACK_TIMER);
  }

  /**
   * Marks an active cell input as invalid or valid
   */
  function setInputValidityUI(cell, input, isValid, errorMessage = '') {
    let feedbackEl = cell.querySelector('.fare-cell-feedback');

    if (!isValid) {
      input.classList.add('is-invalid');
      cell.classList.add('has-error');

      if (!feedbackEl) {
        feedbackEl = document.createElement('span');
        feedbackEl.className = 'fare-cell-feedback';
        cell.appendChild(feedbackEl);
      }
      feedbackEl.textContent = errorMessage;
    } else {
      input.classList.remove('is-invalid');
      cell.classList.remove('has-error');
      if (feedbackEl) feedbackEl.remove();
    }

    window.DraftStateManager?.syncToolbarState();
  }

  /**
   * Restores the cell from an <input> back to its static currency <span>
   */
  function closeInlineEditor(cell, committedPrice) {
    const valueSpan = cell.querySelector('.fare-cell-value');
    const input = cell.querySelector('.fare-inline-input');
    const feedbackEl = cell.querySelector('.fare-cell-feedback');

    if (input) input.remove();
    if (feedbackEl) feedbackEl.remove();

    cell.classList.remove('has-error', 'is-editing');
    cell.dataset.value = committedPrice;

    if (valueSpan) {
      valueSpan.textContent = formatCurrencyDisplay(committedPrice);
      valueSpan.hidden = false;
    }
  }

  /**
   * Commits the current input value if valid; otherwise shows error state and blocks commit
   */
  function attemptCommit(cell, input) {
    const result = validateFareInput(input.value, input.validity?.badInput);

    if (!result.valid) {
      setInputValidityUI(cell, input, false, result.reason);
      showGridFeedback(
        `Invalid Fare (${cell.dataset.rowKey} - ${cell.dataset.colKey}): ${result.reason}`,
        'danger'
      );
      return false;
    }

    hideGridFeedback();
    const originalPrice = normalizePrice(cell.dataset.originalPrice) ?? result.normalized;
    closeInlineEditor(cell, result.normalized);

    window.DraftStateManager?.stageChange({
      rowKey: cell.dataset.rowKey,
      colKey: cell.dataset.colKey,
      originalValue: originalPrice,
      newValue: result.normalized,
      cellElement: cell
    });

    return true;
  }

  /**
   * Cancels the active edit and reverts to the cell's value prior to opening the input
   */
  function cancelEdit(cell) {
    const priorValue = normalizePrice(cell.dataset.value) ?? normalizePrice(cell.dataset.originalPrice) ?? '0.00';
    closeInlineEditor(cell, priorValue);
    window.DraftStateManager?.syncToolbarState();
  }

  /**
   * Moves focus to the next or previous inline-editable cell when Tab is pressed
   */
  function focusAdjacentEditableCell(currentCell, backwards = false) {
    const table = currentCell.closest('.fare-matrix-table');
    if (!table) return;

    const editableCells = Array.from(
      table.querySelectorAll('td.fare-cell-container[data-inline-editable="true"]')
    );
    const currentIndex = editableCells.indexOf(currentCell);
    if (currentIndex === -1) return;

    const targetCell = editableCells[backwards ? currentIndex - 1 : currentIndex + 1];
    if (targetCell) {
      openInlineEditor(targetCell);
    }
  }

  /**
   * Converts a clicked O-D price cell into a focused numeric input
   */
  function openInlineEditor(cell) {
    if (cell.classList.contains('is-editing')) return;

    const valueSpan = cell.querySelector('.fare-cell-value');
    if (!valueSpan) return;

    const rawPrice = normalizePrice(cell.dataset.value) ?? normalizePrice(cell.dataset.originalPrice) ?? '0.00';

    cell.classList.add('is-editing');
    valueSpan.hidden = true;

    const input = document.createElement('input');
    input.type = 'number';
    input.min = '0.00';
    input.step = '0.01';
    input.inputMode = 'decimal';
    input.className = 'fare-inline-input';
    input.value = rawPrice;

    let lastAcceptedValue = rawPrice;
    let isCanceling = false;
    let isOverwriteMode = true;
    let hasDecimalPoint = rawPrice.includes('.');

    input.addEventListener('mousedown', () => {
      isOverwriteMode = false;
    });

    input.addEventListener('keydown', (event) => {
      if (event.ctrlKey || event.metaKey) {
        if (event.key.toLowerCase() === 'a') {
          isOverwriteMode = true;
        }
        return;
      }

      if (event.altKey) return;

      if (event.key === 'Escape') {
        event.preventDefault();
        isCanceling = true;
        cancelEdit(cell);
        hideGridFeedback();
        return;
      }

      if (event.key === 'Enter') {
        event.preventDefault();
        attemptCommit(cell, input);
        return;
      }

      if (event.key === 'Tab') {
        event.preventDefault();
        if (attemptCommit(cell, input)) {
          focusAdjacentEditableCell(cell, event.shiftKey);
        }
        return;
      }

      if (event.key === 'ArrowDown' && Number(input.value || 0) <= 0) {
        event.preventDefault();
        return;
      }

      if (
        event.key === 'ArrowLeft' ||
        event.key === 'ArrowRight' ||
        event.key === 'ArrowUp' ||
        event.key === 'ArrowDown' ||
        event.key === 'Home' ||
        event.key === 'End'
      ) {
        isOverwriteMode = false;
        return;
      }

      if (event.key === 'Backspace' || event.key === 'Delete') {
        if (isOverwriteMode) {
          event.preventDefault();
          isOverwriteMode = false;
          hasDecimalPoint = false;
          input.value = '';
          lastAcceptedValue = '';
          setInputValidityUI(cell, input, false, 'Fare cannot be blank.');
        }
        return;
      }

      if (ALLOWED_CONTROL_KEYS.has(event.key)) return;

      const isDigit = /^[0-9]$/.test(event.key);
      const isDot = event.key === '.';

      if (!isDigit && !isDot) {
        event.preventDefault();
        return;
      }

      if (isOverwriteMode) {
        isOverwriteMode = false;
        hasDecimalPoint = isDot;
        input.value = '';
        lastAcceptedValue = '';
        return;
      }

      if (isDot && (hasDecimalPoint || input.value.includes('.'))) {
        event.preventDefault();
        return;
      }

      if (isDot) {
        hasDecimalPoint = true;
      }
    });

    input.addEventListener('paste', (event) => {
      event.preventDefault();
      isOverwriteMode = false;

      const rawPaste = (event.clipboardData || window.clipboardData).getData('text') || '';
      const cleaned = rawPaste.trim().replace(/^\$\s*/, '');

      if (CURRENCY_REGEX.test(cleaned)) {
        input.value = cleaned;
        lastAcceptedValue = cleaned;
        hasDecimalPoint = cleaned.includes('.');
        setInputValidityUI(cell, input, true);
      } else {
        setInputValidityUI(cell, input, false, 'Pasted value must be a positive amount (max 2 decimals).');
        showGridFeedback(
          `Invalid Pasted Fare (${cell.dataset.rowKey} - ${cell.dataset.colKey}): Pasted value must be a positive amount with up to 2 decimal places.`,
          'danger'
        );
      }
    });

    input.addEventListener('input', () => {
      if (input.validity?.badInput) {
        setInputValidityUI(cell, input, false, 'Invalid numeric format.');
        return;
      }

      const val = input.value;
      if (val === '') {
        lastAcceptedValue = '';
        hasDecimalPoint = false;
        setInputValidityUI(cell, input, false, 'Fare cannot be blank.');
        return;
      }

      if (!PARTIAL_INPUT_REGEX.test(val)) {
        input.value = lastAcceptedValue;
        hasDecimalPoint = lastAcceptedValue.includes('.');
        return;
      }

      lastAcceptedValue = val;
      hasDecimalPoint = val.includes('.');

      const check = validateFareInput(val, false);
      setInputValidityUI(cell, input, check.valid, check.reason || '');
    });

    input.addEventListener('blur', () => {
      if (isCanceling || !cell.classList.contains('is-editing')) return;

      const committed = attemptCommit(cell, input);
      if (!committed) {
        requestAnimationFrame(() => {
          if (cell.contains(input)) input.focus();
        });
      }
    });

    cell.appendChild(input);
    input.focus();
    input.select();
  }

  /**
   * Initializes delegated event listeners on all fare matrix tables
   */
  function initFareGridInlineEditing() {
    const tables = document.querySelectorAll('.fare-matrix-table');

    tables.forEach((table) => {
      table.addEventListener('click', (event) => {
        if (event.target.closest('.fare-cell-revert-btn')) return;

        const cell = event.target.closest('td.fare-cell-container');
        if (!cell || !table.contains(cell)) return;

        const existingInvalidInput = table.querySelector('.fare-inline-input.is-invalid');
        if (existingInvalidInput && !cell.contains(existingInvalidInput)) {
          existingInvalidInput.focus();
          return;
        }

        const isEditable = cell.dataset.inlineEditable === 'true';
        const status = cell.dataset.status;

        if (!isEditable || status !== 'ACTIVE') {
          cell.classList.add('cell-locked-feedback');
          setTimeout(() => cell.classList.remove('cell-locked-feedback'), 600);

          if (status === 'NOT_SOLD') {
            showGridFeedback(
              `Route Not Sold: ${cell.dataset.rowKey} (${cell.dataset.colKey}) is flagged as NOT_SOLD. Enable product availability before editing its price.`,
              'warning'
            );
          } else if (status === 'NA') {
            showGridFeedback(
              `Route Not Available: ${cell.dataset.rowKey} (${cell.dataset.colKey}) is N/A (unserved combination) and cannot be priced.`,
              'info'
            );
          }
          return;
        }

        openInlineEditor(cell);
      });
    });
  }

  function showRateTierModalError(message) {
    const wrapper = document.getElementById('rateTierModalFeedback');
    if (!wrapper) return;
    const textEl = wrapper.querySelector('.feedback-card-text');
    if (textEl) {
      textEl.textContent = message;
    }
    wrapper.hidden = false;
  }

  function hideRateTierModalError() {
    const wrapper = document.getElementById('rateTierModalFeedback');
    if (!wrapper) return;
    const textEl = wrapper.querySelector('.feedback-card-text');
    if (textEl) {
      textEl.textContent = '';
    }
    wrapper.hidden = true;
  }

  /**
   * Attaches keystroke masking, paste sanitization, and numeric validation to a currency input.
   */
  function attachCurrencyMasking(input, { onValidityChange, onCommit, onEscape, onValidPaste }) {
    let lastAcceptedValue = input.value;
    let isOverwriteMode = false;
    let hasDecimalPoint = input.value.includes('.');

    const syncStateFromInput = () => {
      lastAcceptedValue = input.value;
      hasDecimalPoint = lastAcceptedValue.includes('.');
    };

    input.addEventListener('focus', () => {
      isOverwriteMode = true;
      hasDecimalPoint = input.value.includes('.');
      input.select();
    });

    input.addEventListener('mousedown', () => {
      isOverwriteMode = false;
    });

    input.addEventListener('keydown', (event) => {
      if (event.ctrlKey || event.metaKey) {
        if (event.key.toLowerCase() === 'a') {
          isOverwriteMode = true;
        }
        return;
      }

      if (event.altKey) return;

      if (event.key === 'Escape') {
        if (typeof onEscape === 'function') {
          event.preventDefault();
          event.stopPropagation();
          onEscape();
          syncStateFromInput();
          isOverwriteMode = false;
        }
        return;
      }

      if (event.key === 'Enter') {
        event.preventDefault();
        if (typeof onCommit === 'function') {
          onCommit();
          syncStateFromInput();
        }
        return;
      }

      if (event.key === 'ArrowDown' && Number(input.value || 0) <= 0.01) {
        event.preventDefault();
        return;
      }

      if (
        event.key === 'ArrowLeft' ||
        event.key === 'ArrowRight' ||
        event.key === 'ArrowUp' ||
        event.key === 'ArrowDown' ||
        event.key === 'Home' ||
        event.key === 'End'
      ) {
        isOverwriteMode = false;
        return;
      }

      if (event.key === 'Backspace' || event.key === 'Delete') {
        if (isOverwriteMode) {
          event.preventDefault();
          isOverwriteMode = false;
          hasDecimalPoint = false;
          input.value = '';
          lastAcceptedValue = '';
          onValidityChange(false, 'Fare cannot be blank.');
        }
        return;
      }

      if (ALLOWED_CONTROL_KEYS.has(event.key)) return;

      const isDigit = /^[0-9]$/.test(event.key);
      const isDot = event.key === '.';

      if (!isDigit && !isDot) {
        event.preventDefault();
        return;
      }

      if (isOverwriteMode) {
        isOverwriteMode = false;
        hasDecimalPoint = isDot;
        input.value = '';
        lastAcceptedValue = '';
        return;
      }

      if (isDot && (hasDecimalPoint || input.value.includes('.'))) {
        event.preventDefault();
        return;
      }

      if (isDot) {
        hasDecimalPoint = true;
      }
    });

    input.addEventListener('paste', (event) => {
      event.preventDefault();
      isOverwriteMode = false;

      const rawPaste = (event.clipboardData || window.clipboardData).getData('text') || '';
      const cleaned = rawPaste.trim().replace(/^\$\s*/, '');
      const check = validateTierPriceInput(cleaned, false);

      if (check.valid) {
        input.value = check.normalized;
        lastAcceptedValue = check.normalized;
        hasDecimalPoint = true;
        onValidityChange(true, '');
        if (typeof onValidPaste === 'function') {
          onValidPaste(check.normalized);
          syncStateFromInput();
        }
      } else {
        onValidityChange(false, check.reason);
      }
    });

    input.addEventListener('input', () => {
      if (input.validity?.badInput) {
        onValidityChange(false, 'Invalid numeric format.');
        return;
      }

      const val = input.value;
      if (val === '') {
        lastAcceptedValue = '';
        hasDecimalPoint = false;
        onValidityChange(false, 'Fare cannot be blank.');
        return;
      }

      if (!PARTIAL_INPUT_REGEX.test(val)) {
        input.value = lastAcceptedValue;
        hasDecimalPoint = lastAcceptedValue.includes('.');
        return;
      }

      lastAcceptedValue = val;
      hasDecimalPoint = val.includes('.');

      const check = validateTierPriceInput(val, false);
      onValidityChange(check.valid, check.reason || '');
    });

    return { syncStateFromInput };
  }

  /**
   * Resolves a matrix cell on .fare-matrix-table by row and column zone codes.
   */
  function findMatrixZoneCell(rowKey, colKey) {
    const table = document.querySelector('.fare-matrix-table');
    if (!table) return null;

    const normRow = normalizeZoneKey(rowKey);
    const normCol = normalizeZoneKey(colKey);
    if (!normRow || !normCol) return null;

    const cells = table.querySelectorAll('td.fare-cell-container');
    for (const cell of cells) {
      if (
        normalizeZoneKey(cell.dataset.rowKey) === normRow &&
        normalizeZoneKey(cell.dataset.colKey) === normCol
      ) {
        return cell;
      }
    }
    return null;
  }

  /**
   * Computes the next unused tier code & display name from existing table rows and created drafts.
   */
  function computeNextAvailableTier(modal, initialCode, initialName) {
    const usedCodes = new Set();
    modal.querySelectorAll('.rate-tier-table tbody tr[data-tier-code]').forEach((row) => {
      const code = normalizeTierCode(row.dataset.tierCode);
      if (code) usedCodes.add(code);
    });

    window.DraftStateManager?.getPendingCreatedTiers?.().forEach((entry) => {
      const code = normalizeTierCode(entry.tierCode);
      if (code) usedCodes.add(code);
    });

    const fallbackCode = normalizeTierCode(initialCode) || 'TIER_A';
    if (!usedCodes.has(fallbackCode)) {
      return {
        tierCode: fallbackCode,
        displayName: (initialName || `Tier ${fallbackCode.replace(/^TIER_/, '')}`).trim()
      };
    }

    let maxLetterCode = 64; // 'A' - 1
    let maxNumeric = 0;
    let usesNumeric = false;

    usedCodes.forEach((code) => {
      const suffix = code.replace(/^TIER_/, '');
      if (/^[A-Z]$/.test(suffix)) {
        maxLetterCode = Math.max(maxLetterCode, suffix.charCodeAt(0));
      } else if (/^\d+$/.test(suffix)) {
        usesNumeric = true;
        maxNumeric = Math.max(maxNumeric, Number.parseInt(suffix, 10));
      }
    });

    if (usesNumeric && maxLetterCode < 65) {
      const nextNum = maxNumeric + 1;
      return {
        tierCode: `TIER_${nextNum}`,
        displayName: `Tier ${nextNum}`
      };
    }

    const nextIndex = Math.max(maxLetterCode - 65 + 1, 0);
    if (nextIndex < 26) {
      const letter = String.fromCharCode(65 + nextIndex);
      return {
        tierCode: `TIER_${letter}`,
        displayName: `Tier ${letter}`
      };
    }

    const fallbackIndex = usedCodes.size + 1;
    return {
      tierCode: `TIER_${fallbackIndex}`,
      displayName: `Tier ${fallbackIndex}`
    };
  }

  /**
   * Wires the collapsible Create & Assign New Rate Tier panel inside #rateTierManagerModal.
   */
  function initCreateRateTierPanel(modal) {
    const collapseEl = document.getElementById('createRateTierCollapse');
    if (!collapseEl) return;

    const toggleBtn = document.getElementById('toggleCreateTierBtn');
    const toggleLabelSpan = toggleBtn?.querySelector('span.text-muted');
    const targetSelect = document.getElementById('newTierTargetSelect');
    const priceInput = document.getElementById('newTierPriceInput');
    const originSelect = document.getElementById('newTierOriginZone');
    const destSelect = document.getElementById('newTierDestZone');
    const mirrorCheckbox = document.getElementById('newTierSymmetricCheck');
    const addBtn = document.getElementById('addNewRateTierBtn');
    const closeBtn = document.getElementById('closeCreateTierBtn');

    if (!priceInput || !originSelect || !destSelect || !addBtn) return;

    const newOption = targetSelect?.querySelector('option[value="__NEW__"]') || null;
    const initialNextCode = normalizeTierCode(
      modal.dataset.nextTierCode || collapseEl.dataset.nextTierCode || newOption?.dataset.tierCode || 'TIER_A'
    );
    const initialNextName = (
      modal.dataset.nextTierName ||
      collapseEl.dataset.nextTierName ||
      newOption?.dataset.tierName ||
      `Tier ${initialNextCode.replace(/^TIER_/, '')}`
    ).trim();

    let currentNextTier = { tierCode: initialNextCode, displayName: initialNextName };

    const inlineFeedbackEl = document.getElementById('newTierInlineFeedback') || (() => {
      const el = document.createElement('span');
      el.id = 'newTierInlineFeedback';
      el.className = 'fare-cell-feedback d-block mt-2';
      el.hidden = true;
      collapseEl.querySelector('#createRateTierSection')?.appendChild(el);
      return el;
    })();

    const setInlineFeedback = (message = '') => {
      if (!inlineFeedbackEl) return;
      inlineFeedbackEl.textContent = message;
      inlineFeedbackEl.hidden = !message;
    };

    const setPriceValidity = (isValid, message = '') => {
      priceInput.classList.toggle('is-invalid', !isValid);
      setInlineFeedback(isValid ? '' : message);
    };

    const setZoneSelectValidity = (selectEl, isValid) => {
      if (!selectEl) return;
      selectEl.classList.toggle('is-invalid', !isValid);
    };

    const setPanelFeedback = (message = '') => {
      setInlineFeedback(message);
    };

    const syncNextTierLabels = () => {
      currentNextTier = computeNextAvailableTier(modal, initialNextCode, initialNextName);
      modal.dataset.nextTierCode = currentNextTier.tierCode;
      modal.dataset.nextTierName = currentNextTier.displayName;
      collapseEl.dataset.nextTierCode = currentNextTier.tierCode;
      collapseEl.dataset.nextTierName = currentNextTier.displayName;

      if (toggleLabelSpan) {
        toggleLabelSpan.textContent = `(${currentNextTier.displayName})`;
      }
      if (newOption) {
        newOption.dataset.tierCode = currentNextTier.tierCode;
        newOption.dataset.tierName = currentNextTier.displayName;
        newOption.textContent = `Create ${currentNextTier.displayName}`;
      }
    };

    const syncCreatedTierOptions = () => {
      if (!targetSelect) return;
      const createdTiers = window.DraftStateManager?.getPendingCreatedTiers?.() || [];
      const createdMap = new Map(createdTiers.map((entry) => [normalizeTierCode(entry.tierCode), entry]));

      Array.from(targetSelect.options).forEach((opt) => {
        if (opt.value === '__NEW__') return;
        const optCode = normalizeTierCode(opt.value);
        if (opt.dataset.createdDraft === 'true' && !createdMap.has(optCode)) {
          opt.remove();
        }
      });

      createdMap.forEach((entry, code) => {
        let opt = Array.from(targetSelect.options).find(
          (candidate) => normalizeTierCode(candidate.value) === code
        );
        if (!opt) {
          opt = document.createElement('option');
          opt.value = code;
          opt.dataset.createdDraft = 'true';
          if (newOption && newOption.nextSibling) {
            targetSelect.insertBefore(opt, newOption.nextSibling);
          } else {
            targetSelect.appendChild(opt);
          }
        }
        opt.dataset.price = entry.newValue;
        opt.textContent = `${entry.displayName} ($${entry.newValue} — Draft)`;
      });

      if (!targetSelect.value) {
        targetSelect.value = '__NEW__';
      }

      const selectedCode = normalizeTierCode(targetSelect.value);
      if (selectedCode && createdMap.has(selectedCode)) {
        const selectedEntry = createdMap.get(selectedCode);
        priceInput.value = selectedEntry.newValue;
        priceMaskController?.syncStateFromInput();
        setPriceValidity(true);
      }
    };

    const resetPanelValidation = () => {
      setPriceValidity(true);
      setZoneSelectValidity(originSelect, true);
      setZoneSelectValidity(destSelect, true);
      setPanelFeedback('');
    };

    const formatOrValidatePriceInput = () => {
      const check = validateTierPriceInput(priceInput.value, priceInput.validity?.badInput);
      if (check.valid) {
        priceInput.value = check.normalized;
        setPriceValidity(true);
      } else {
        setPriceValidity(false, check.reason);
      }
      priceMaskController.syncStateFromInput();
    };

    const priceMaskController = attachCurrencyMasking(priceInput, {
      onValidityChange: (isValid, reason) => {
        setPriceValidity(isValid, reason);
      },
      onCommit: () => {
        formatOrValidatePriceInput();
      },
      onEscape: () => {
        priceInput.value = '';
        resetPanelValidation();
        priceInput.blur();
      }
    });

    priceInput.addEventListener('blur', () => {
      if (priceInput.value.trim() === '' && !priceInput.classList.contains('is-invalid')) {
        return;
      }
      formatOrValidatePriceInput();
    });

    if (targetSelect) {
      targetSelect.addEventListener('change', () => {
        resetPanelValidation();
        const selectedVal = targetSelect.value;

        if (selectedVal === '__NEW__') {
          priceInput.readOnly = false;
          priceInput.value = '';
          priceMaskController.syncStateFromInput();
          priceInput.focus();
          return;
        }

        const selectedCode = normalizeTierCode(selectedVal);
        const createdEntry = window.DraftStateManager?.getPendingCreatedTiers?.()
          .find((entry) => normalizeTierCode(entry.tierCode) === selectedCode);

        if (createdEntry) {
          priceInput.readOnly = false;
          priceInput.value = createdEntry.newValue;
          priceMaskController.syncStateFromInput();
          return;
        }

        const selectedOpt = targetSelect.selectedOptions?.[0];
        const existingRate = normalizePrice(selectedOpt?.dataset.price);
        if (existingRate) {
          priceInput.value = existingRate;
          priceMaskController.syncStateFromInput();
        }
      });
    }

    originSelect.addEventListener('change', () => {
      if (originSelect.value) {
        setZoneSelectValidity(originSelect, true);
        setPanelFeedback('');
      }
    });

    destSelect.addEventListener('change', () => {
      if (destSelect.value) {
        setZoneSelectValidity(destSelect, true);
        setPanelFeedback('');
      }
    });

    addBtn.addEventListener('click', () => {
      const selectedTarget = targetSelect ? targetSelect.value : '__NEW__';
      const normalizedTargetCode = normalizeTierCode(selectedTarget);
      const isCreatingNew = selectedTarget === '__NEW__';
      const isUpdatingCreated = !isCreatingNew && Boolean(window.DraftStateManager?.hasCreatedTier?.(normalizedTargetCode));

      if (!isCreatingNew && !isUpdatingCreated) {
        setPanelFeedback('Select "+ Create New Tier" or an in-progress new draft tier to assign zone pairs.');
        return;
      }

      const priceCheck = validateTierPriceInput(priceInput.value, priceInput.validity?.badInput);
      if (!priceCheck.valid) {
        setPriceValidity(false, priceCheck.reason);
        priceInput.focus();
        return;
      }

      priceInput.value = priceCheck.normalized;
      priceMaskController.syncStateFromInput();
      setPriceValidity(true);

      const originCode = originSelect.value.trim();
      const destCode = destSelect.value.trim();
      const hasOrigin = originCode !== '';
      const hasDest = destCode !== '';

      setZoneSelectValidity(originSelect, hasOrigin);
      setZoneSelectValidity(destSelect, hasDest);

      if (!hasOrigin || !hasDest) {
        setPanelFeedback('Select both an origin zone and a destination zone.');
        (!hasOrigin ? originSelect : destSelect).focus();
        return;
      }

      const forwardCell = findMatrixZoneCell(originCode, destCode);
      if (!forwardCell || forwardCell.dataset.status !== 'ACTIVE') {
        setZoneSelectValidity(originSelect, false);
        setZoneSelectValidity(destSelect, false);
        setPanelFeedback('Selected zone pair is not active on the matrix and cannot be assigned to a tier.');
        return;
      }

      const pairs = [{ rowKey: forwardCell.dataset.rowKey, colKey: forwardCell.dataset.colKey }];
      const shouldMirror = Boolean(mirrorCheckbox?.checked)
        && normalizeZoneKey(originCode) !== normalizeZoneKey(destCode);

      if (shouldMirror) {
        const reverseCell = findMatrixZoneCell(destCode, originCode);
        if (reverseCell && reverseCell.dataset.status === 'ACTIVE') {
          pairs.push({ rowKey: reverseCell.dataset.rowKey, colKey: reverseCell.dataset.colKey });
        }
      }

      const targetTierCode = isCreatingNew ? currentNextTier.tierCode : normalizedTargetCode;
      const targetDisplayName = isCreatingNew
        ? currentNextTier.displayName
        : (window.DraftStateManager?.getPendingCreatedTiers?.()
          .find((entry) => normalizeTierCode(entry.tierCode) === normalizedTargetCode)?.displayName
          || `Tier ${normalizedTargetCode.replace(/^TIER_/, '')}`);

      const staged = window.DraftStateManager?.stageCreatedTier?.({
        tierCode: targetTierCode,
        displayName: targetDisplayName,
        newValue: priceCheck.normalized,
        pairs
      });

      if (!staged) {
        setPanelFeedback('Unable to stage rate tier assignment. Verify the price and zone selection.');
        return;
      }

      resetPanelValidation();
      syncCreatedTierOptions();
      syncNextTierLabels();

      if (targetSelect) {
        targetSelect.value = targetTierCode;
      }

      originSelect.value = '';
      destSelect.value = '';
      originSelect.focus();
    });

    if (closeBtn) {
      closeBtn.addEventListener('click', () => {
        resetPanelValidation();
      });
    }

    collapseEl.addEventListener('hidden.bs.collapse', () => {
      resetPanelValidation();
    });

    const tbody = modal.querySelector('.rate-tier-table tbody');
    if (tbody && typeof MutationObserver !== 'undefined') {
      const observer = new MutationObserver(() => {
        syncCreatedTierOptions();
        syncNextTierLabels();
      });
      observer.observe(tbody, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ['data-value']
      });
    }

    syncCreatedTierOptions();
    syncNextTierLabels();
  }

  /**
   * Applies O-D inline numeric input masking, validation, and DraftStateManager staging to Manage Rate Tiers modal inputs
   */
  function initRateTierModalInputs() {
    const modal = document.getElementById('rateTierManagerModal');
    if (!modal) return;

    const controllers = new Map();

    const bindTierPriceInput = (input) => {
      if (!input || controllers.has(input)) return controllers.get(input);

      const row = input.closest('tr');
      const updateCell = input.closest('.rate-tier-update-cell') || input.closest('td');
      const feedbackEl = updateCell?.querySelector('.rate-tier-input-feedback');
      const tierCode = normalizeTierCode(input.dataset.tierCode || row?.dataset.tierCode);
      const tierName = (input.dataset.tierName || row?.querySelector('.tier-color-cell')?.textContent || tierCode).trim();
      const originalPrice = normalizePrice(input.dataset.originalPrice) ?? normalizePrice(input.value) ?? '';

      const setValidity = (isValid, message = '') => {
        input.classList.toggle('is-invalid', !isValid);
        if (updateCell) {
          updateCell.classList.toggle('has-error', !isValid);
        }
        if (feedbackEl) {
          feedbackEl.textContent = isValid ? '' : message;
          feedbackEl.hidden = isValid;
        }
        if (isValid && modal.querySelector('.rate-tier-price-input.is-invalid') === null) {
          hideRateTierModalError();
        }
        window.DraftStateManager?.syncToolbarState();
      };

      const commitTierInput = () => {
        const check = validateTierPriceInput(input.value, input.validity?.badInput);
        if (!check.valid) {
          setValidity(false, check.reason);
          return { valid: false, reason: check.reason, tierCode, tierName, input };
        }

        input.value = check.normalized;
        setValidity(true);

        const currentAffectedCount = Number(input.dataset.affectedCount || 0);
        window.DraftStateManager?.stageTierChange({
          tierCode,
          displayName: tierName,
          originalValue: originalPrice,
          newValue: check.normalized,
          affectedCount: currentAffectedCount,
          inputElement: input
        });

        return { valid: true, normalized: check.normalized, tierCode, tierName, input };
      };

      const revertOrResetTierInput = () => {
        if (window.DraftStateManager?.hasCreatedTier?.(tierCode)) {
          const existingCreated = window.DraftStateManager.getPendingCreatedTiers()
            .find((entry) => normalizeTierCode(entry.tierCode) === tierCode);
          input.value = existingCreated ? existingCreated.newValue : originalPrice;
          setValidity(true);
          return;
        }

        const reverted = window.DraftStateManager?.revertTier(tierCode);
        if (!reverted) {
          input.value = originalPrice;
        }
        setValidity(true);
      };

      const sanitizeInvalidOnModalClose = () => {
        if (!input.classList.contains('is-invalid')) return;

        const existingCreated = window.DraftStateManager?.getPendingCreatedTiers?.()
          .find((entry) => normalizeTierCode(entry.tierCode) === tierCode);
        const existingDraft = window.DraftStateManager?.getPendingTierChanges?.()
          .find((entry) => normalizeTierCode(entry.tierCode) === tierCode);
        const fallbackValue = existingCreated?.newValue ?? existingDraft?.newValue ?? originalPrice;

        input.value = fallbackValue;
        maskController.syncStateFromInput();
        setValidity(true);
      };

      const maskController = attachCurrencyMasking(input, {
        onValidityChange: (isValid, reason) => setValidity(isValid, reason),
        onCommit: () => commitTierInput(),
        onEscape: () => {
          revertOrResetTierInput();
          input.blur();
        },
        onValidPaste: () => commitTierInput()
      });

      input.addEventListener('blur', () => {
        commitTierInput();
        maskController.syncStateFromInput();
      });

      const controller = { commitTierInput, sanitizeInvalidOnModalClose };
      controllers.set(input, controller);
      return controller;
    };

    modal.querySelectorAll('input.rate-tier-price-input').forEach((input) => {
      bindTierPriceInput(input);
    });

    const tbody = modal.querySelector('.rate-tier-table tbody');
    if (tbody && typeof MutationObserver !== 'undefined') {
      const rowObserver = new MutationObserver(() => {
        tbody.querySelectorAll('input.rate-tier-price-input').forEach((input) => {
          bindTierPriceInput(input);
        });
        Array.from(controllers.keys()).forEach((input) => {
          if (!modal.contains(input)) {
            controllers.delete(input);
          }
        });
      });
      rowObserver.observe(tbody, { childList: true });
    }

    initCreateRateTierPanel(modal);

    const applyBtn = document.getElementById('applyRateTierDraftsBtn');
    if (applyBtn) {
      applyBtn.addEventListener('click', () => {
        const liveInputs = Array.from(modal.querySelectorAll('input.rate-tier-price-input'));
        const results = liveInputs.map((input) => bindTierPriceInput(input).commitTierInput());
        const invalidResults = results.filter((res) => !res.valid);

        if (invalidResults.length > 0) {
          const firstInvalid = invalidResults[0];
          const extraSuffix = invalidResults.length > 1
            ? ` (${invalidResults.length} rate tiers have invalid entries.)`
            : '';
          showRateTierModalError(
            `Invalid Rate (${firstInvalid.tierName}): ${firstInvalid.reason}${extraSuffix}`
          );
          modal.querySelector('.modal-body')?.scrollTo({ top: 0, behavior: 'smooth' });
          firstInvalid.input.focus();
          return;
        }

        hideRateTierModalError();
        window.bootstrap?.Modal.getOrCreateInstance(modal)?.hide();
      });
    }

    modal.addEventListener('hidden.bs.modal', () => {
      controllers.forEach((ctrl) => ctrl.sanitizeInvalidOnModalClose());
      hideRateTierModalError();
      const createCollapse = document.getElementById('createRateTierCollapse');
      if (createCollapse) {
        window.bootstrap?.Collapse.getInstance(createCollapse)?.hide();
      }
    });
  }

  function initFareGrid() {
    initFareGridInlineEditing();
    initRateTierModalInputs();
  }

  if (typeof document === 'undefined') return;

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', initFareGrid);
  } else {
    initFareGrid();
  }
})();