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
    // Initial cell activation highlights the full number so typing overwrites it
    let isOverwriteMode = true;
    let hasDecimalPoint = rawPrice.includes('.');

    // Clicking inside the already-open input places the caret at a specific position and exits overwrite mode
    input.addEventListener('mousedown', () => {
      isOverwriteMode = false;
    });

    // Keystroke masking: handle overwrite-on-type and block invalid characters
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

      // Block Down arrow from stepping into negative numbers
      if (event.key === 'ArrowDown' && Number(input.value || 0) <= 0) {
        event.preventDefault();
        return;
      }

      // Moving the cursor with navigation keys places the caret at a specific position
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

      // Pressing Backspace/Delete while the full cell value is highlighted clears the field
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

      // If the cell was just selected and the cursor wasn't placed at a specific position, overwrite the value
      if (isOverwriteMode) {
        isOverwriteMode = false;
        hasDecimalPoint = isDot;
        input.value = '';
        lastAcceptedValue = '';
        return;
      }

      // Block a second decimal point
      if (isDot && (hasDecimalPoint || input.value.includes('.'))) {
        event.preventDefault();
        return;
      }

      if (isDot) {
        hasDecimalPoint = true;
      }
    });

    // Paste handling: strip leading '$' or spaces and validate format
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

    // Real-time input sanitization & validation feedback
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

      // Revert if typing exceeds two decimal places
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

    // Blur handling: commit valid edits; keep invalid inputs highlighted until fixed or canceled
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

        // Keep focus on any cell that currently has an unresolved invalid input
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
   * Applies O-D inline numeric input masking, validation, and DraftStateManager staging to Manage Rate Tiers modal inputs
   */
  function initRateTierModalInputs() {
    const modal = document.getElementById('rateTierManagerModal');
    if (!modal) return;

    const inputs = modal.querySelectorAll('input.rate-tier-price-input');
    const controllers = [];

    inputs.forEach((input) => {
      const row = input.closest('tr');
      const updateCell = input.closest('.rate-tier-update-cell') || input.closest('td');
      const feedbackEl = updateCell?.querySelector('.rate-tier-input-feedback');
      const tierCode = (input.dataset.tierCode || row?.dataset.tierCode || '').trim().toUpperCase();
      const tierName = (input.dataset.tierName || row?.querySelector('.tier-color-cell')?.textContent || tierCode).trim();
      const originalPrice = normalizePrice(input.dataset.originalPrice) ?? normalizePrice(input.value) ?? '';
      const affectedCount = Number(input.dataset.affectedCount || 0);

      let lastAcceptedValue = input.value;
      let isOverwriteMode = false;
      let hasDecimalPoint = input.value.includes('.');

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
        lastAcceptedValue = check.normalized;
        hasDecimalPoint = true;
        setValidity(true);

        window.DraftStateManager?.stageTierChange({
          tierCode,
          displayName: tierName,
          originalValue: originalPrice,
          newValue: check.normalized,
          affectedCount,
          inputElement: input
        });

        return { valid: true, normalized: check.normalized, tierCode, tierName, input };
      };

      const revertOrResetTierInput = () => {
        const reverted = window.DraftStateManager?.revertTier(tierCode);
        if (!reverted) {
          input.value = originalPrice;
        }
        lastAcceptedValue = normalizePrice(input.value) ?? originalPrice;
        hasDecimalPoint = lastAcceptedValue.includes('.');
        isOverwriteMode = false;
        setValidity(true);
      };

      const sanitizeInvalidOnModalClose = () => {
        if (!input.classList.contains('is-invalid')) return;

        const existingDraft = window.DraftStateManager?.getPendingTierChanges?.()
          .find((entry) => entry.tierCode === tierCode);
        const fallbackValue = existingDraft ? existingDraft.newValue : originalPrice;

        input.value = fallbackValue;
        lastAcceptedValue = fallbackValue;
        hasDecimalPoint = fallbackValue.includes('.');
        isOverwriteMode = false;
        setValidity(true);
      };

      controllers.push({ commitTierInput, sanitizeInvalidOnModalClose });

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
          event.preventDefault();
          event.stopPropagation();
          revertOrResetTierInput();
          input.blur();
          return;
        }

        if (event.key === 'Enter') {
          event.preventDefault();
          commitTierInput();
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
            setValidity(false, 'Fare cannot be blank.');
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
          commitTierInput();
        } else {
          setValidity(false, check.reason);
        }
      });

      input.addEventListener('input', () => {
        if (input.validity?.badInput) {
          setValidity(false, 'Invalid numeric format.');
          return;
        }

        const val = input.value;
        if (val === '') {
          lastAcceptedValue = '';
          hasDecimalPoint = false;
          setValidity(false, 'Fare cannot be blank.');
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
        setValidity(check.valid, check.reason || '');
      });

      input.addEventListener('blur', () => {
        commitTierInput();
      });
    });

    const applyBtn = document.getElementById('applyRateTierDraftsBtn');
    if (applyBtn) {
      applyBtn.addEventListener('click', () => {
        const results = controllers.map((ctrl) => ctrl.commitTierInput());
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