import { describe, it, beforeEach } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const DraftStateManager = require('../../main/resources/static/js/draft-manager.js');

describe('DraftStateManager Unit Tests', () => {
  beforeEach(() => {
    delete globalThis.document;
    DraftStateManager.discardAll();
  });

  it('starts with an empty draft state (count = 0, isDirty = false)', () => {
    assert.equal(DraftStateManager.getDraftCount(), 0);
    assert.equal(DraftStateManager.getTierDraftCount(), 0);
    assert.equal(DraftStateManager.isDirty(), false);
    assert.deepEqual(DraftStateManager.getPendingChanges(), []);
    assert.deepEqual(DraftStateManager.getPendingTierChanges(), []);
  });

  it('stages valid rate modifications and normalizes prices to two decimal places', () => {
    const stagedFirst = DraftStateManager.stageCellChange(
      'Midtown / W. 39th St',
      'Adult One-Way',
      '13.25',
      '14'
    );
    const stagedSecond = DraftStateManager.stageCellChange(
      'Brookfield Place',
      'Child One-Way',
      '9.00',
      '10.5'
    );

    assert.equal(stagedFirst, true);
    assert.equal(stagedSecond, true);
    assert.equal(DraftStateManager.getDraftCount(), 2);
    assert.equal(DraftStateManager.isDirty(), true);

    const pending = DraftStateManager.getPendingChanges();
    assert.equal(pending.length, 2);
    assert.equal(pending[0].destination, 'Midtown / W. 39th St');
    assert.equal(pending[0].product, 'Adult One-Way');
    assert.equal(pending[0].originalValue, '13.25');
    assert.equal(pending[0].newValue, '14.00');
    assert.equal(pending[1].originalValue, '9.00');
    assert.equal(pending[1].newValue, '10.50');
  });

  it('overwrites an existing cell entry when edited again without double counting', () => {
    DraftStateManager.stageCellChange('Midtown / W. 39th St', 'Adult One-Way', '13.25', '14.00');
    DraftStateManager.stageCellChange('Midtown / W. 39th St', 'Adult One-Way', '13.25', '15.50');

    assert.equal(DraftStateManager.getDraftCount(), 1);
    const [entry] = DraftStateManager.getPendingChanges();
    assert.equal(entry.originalValue, '13.25');
    assert.equal(entry.newValue, '15.50');
  });

  it('ignores false mutations when newValue equals originalValue and removes draft if edited back to baseline', () => {
    const unchangedResult = DraftStateManager.stageCellChange(
      'Midtown / W. 39th St',
      'Adult One-Way',
      '13.25',
      '13.250'
    );
    assert.equal(unchangedResult, false);
    assert.equal(DraftStateManager.getDraftCount(), 0);
    assert.equal(DraftStateManager.isDirty(), false);

    DraftStateManager.stageCellChange('Midtown / W. 39th St', 'Adult One-Way', '13.25', '14.00');
    assert.equal(DraftStateManager.getDraftCount(), 1);

    const revertedViaEdit = DraftStateManager.stageCellChange(
      'Midtown / W. 39th St',
      'Adult One-Way',
      '13.25',
      '13.25'
    );
    assert.equal(revertedViaEdit, false);
    assert.equal(DraftStateManager.getDraftCount(), 0);
    assert.equal(DraftStateManager.isDirty(), false);
  });

  it('rejects missing coordinates or non-numeric prices', () => {
    assert.equal(DraftStateManager.stageCellChange('', 'Adult One-Way', '13.25', '14.00'), false);
    assert.equal(DraftStateManager.stageCellChange('Midtown', '', '13.25', '14.00'), false);
    assert.equal(DraftStateManager.stageCellChange('Midtown', 'Adult One-Way', '13.25', 'abc'), false);
    assert.equal(DraftStateManager.stageCellChange('Midtown', 'Adult One-Way', NaN, '14.00'), false);
    assert.equal(DraftStateManager.getDraftCount(), 0);
  });

  it('reverts a single drafted cell and decrements the pending counter', () => {
    DraftStateManager.stageCellChange('Midtown / W. 39th St', 'Adult One-Way', '13.25', '14.00');
    DraftStateManager.stageCellChange('Brookfield Place', 'Child One-Way', '10.75', '11.25');
    assert.equal(DraftStateManager.getDraftCount(), 2);

    const firstReverted = DraftStateManager.revertCell('Midtown / W. 39th St', 'Adult One-Way');
    assert.equal(firstReverted, true);
    assert.equal(DraftStateManager.getDraftCount(), 1);

    const compositeKey = DraftStateManager.buildCellKey('Brookfield Place', 'Child One-Way');
    const secondReverted = DraftStateManager.revertChange(compositeKey);
    assert.equal(secondReverted, true);
    assert.equal(DraftStateManager.getDraftCount(), 0);
    assert.equal(DraftStateManager.isDirty(), false);
  });

  it('returns false and never decrements below zero when reverting an unmodified cell', () => {
    const result = DraftStateManager.revertCell('Untracked Destination', 'Adult One-Way');
    assert.equal(result, false);
    assert.equal(DraftStateManager.getDraftCount(), 0);
  });

  it('discards all staged changes and returns false when discarding an already clean grid', () => {
    assert.equal(DraftStateManager.discardAll(), false);

    DraftStateManager.stageCellChange('Midtown / W. 39th St', 'Adult One-Way', '13.25', '14.00');
    DraftStateManager.stageCellChange('Brookfield Place', '10-Trip Pass', '127.50', '130.00');
    assert.equal(DraftStateManager.getDraftCount(), 2);

    assert.equal(DraftStateManager.discardAll(), true);
    assert.equal(DraftStateManager.getDraftCount(), 0);
    assert.equal(DraftStateManager.isDirty(), false);
    assert.deepEqual(DraftStateManager.getPendingChanges(), []);
  });

  it('applies .table-warning / .cell-draft classes, mounts revert button, and syncs toolbar when DOM is present', () => {
    const classes = new Set(['fare-cell-container']);
    const valueSpan = {
      textContent: '$13.25',
      hidden: false,
      classList: { add: () => {}, remove: () => {}, contains: () => false }
    };
    let appendedBtn = null;

    const mockCell = {
      dataset: { rowKey: 'Midtown / W. 39th St', colKey: 'Adult One-Way', value: '13.25' },
      classList: {
        add: (...names) => names.forEach((n) => classes.add(n)),
        remove: (...names) => names.forEach((n) => classes.delete(n)),
        contains: (name) => classes.has(name)
      },
      querySelector: (selector) => {
        if (selector === '.fare-cell-value') return valueSpan;
        if (selector === '.fare-cell-revert-btn') return appendedBtn;
        return null;
      },
      appendChild: (el) => {
        appendedBtn = el;
      },
      closest: () => ({
        dataset: { tenant: 'NYW_SANDBOX', filterValue: 'EDGEWTR' }
      })
    };

    const counterBadge = { textContent: '0' };
    const discardBtn = { disabled: true };
    const saveBtn = { disabled: true };

    globalThis.document = {
      querySelectorAll: (selector) =>
        selector === 'td.fare-cell-container' ? [mockCell] : [],
      querySelector: () => null,
      getElementById: (id) => {
        if (id === 'changesCounter') return counterBadge;
        if (id === 'discardDraftsBtn') return discardBtn;
        if (id === 'saveChangesBtn') return saveBtn;
        return null;
      },
      createElement: () => ({
        type: '',
        className: '',
        innerHTML: '',
        title: '',
        addEventListener: () => {},
        remove: () => {
          appendedBtn = null;
        }
      })
    };

    DraftStateManager.stageChange({
      rowKey: 'Midtown / W. 39th St',
      colKey: 'Adult One-Way',
      originalValue: '13.25',
      newValue: '14.50',
      cellElement: mockCell
    });

    assert.equal(classes.has('table-warning'), true);
    assert.equal(classes.has('cell-draft'), true);
    assert.equal(mockCell.dataset.value, '14.50');
    assert.equal(valueSpan.textContent, '$14.50');
    assert.notEqual(appendedBtn, null);
    assert.equal(counterBadge.textContent, '1');
    assert.equal(discardBtn.disabled, false);
    assert.equal(saveBtn.disabled, false);

    DraftStateManager.revertCell('Midtown / W. 39th St', 'Adult One-Way');

    assert.equal(classes.has('table-warning'), false);
    assert.equal(classes.has('cell-draft'), false);
    assert.equal(mockCell.dataset.value, '13.25');
    assert.equal(valueSpan.textContent, '$13.25');
    assert.equal(appendedBtn, null);
    assert.equal(counterBadge.textContent, '0');
    assert.equal(discardBtn.disabled, true);
    assert.equal(saveBtn.disabled, true);
  });

  describe('Zonal Rate Tier Drafts', () => {
    it('stages valid zonal rate tier changes and normalizes tierCode and two-decimal prices', () => {
      const staged = DraftStateManager.stageTierChange({
        tierCode: ' tier_a ',
        displayName: 'Tier A',
        originalValue: '4.00',
        newValue: '5.5',
        affectedCount: 10
      });

      assert.equal(staged, true);
      assert.equal(DraftStateManager.getTierDraftCount(), 1);
      assert.equal(DraftStateManager.getDraftCount(), 1);
      assert.equal(DraftStateManager.isDirty(), true);

      const [tierDraft] = DraftStateManager.getPendingTierChanges();
      assert.equal(tierDraft.tierCode, 'TIER_A');
      assert.equal(tierDraft.displayName, 'Tier A');
      assert.equal(tierDraft.originalValue, '4.00');
      assert.equal(tierDraft.newValue, '5.50');
      assert.equal(tierDraft.affectedCount, 10);
    });

    it('overwrites an existing tier draft when edited again without double counting', () => {
      DraftStateManager.stageTierChange({
        tierCode: 'TIER_A',
        displayName: 'Tier A',
        originalValue: '4.00',
        newValue: '5.50'
      });
      DraftStateManager.stageTierChange({
        tierCode: 'tier_a',
        displayName: 'Tier A',
        originalValue: '4.00',
        newValue: '6.25'
      });

      assert.equal(DraftStateManager.getTierDraftCount(), 1);
      assert.equal(DraftStateManager.getDraftCount(), 1);
      const [tierDraft] = DraftStateManager.getPendingTierChanges();
      assert.equal(tierDraft.originalValue, '4.00');
      assert.equal(tierDraft.newValue, '6.25');
    });

    it('ignores false mutations for rate tiers and removes existing tier draft if edited back to baseline', () => {
      const unchanged = DraftStateManager.stageTierChange({
        tierCode: 'TIER_A',
        originalValue: '4.00',
        newValue: '4'
      });
      assert.equal(unchanged, false);
      assert.equal(DraftStateManager.getTierDraftCount(), 0);
      assert.equal(DraftStateManager.isDirty(), false);

      DraftStateManager.stageTierChange({
        tierCode: 'TIER_A',
        originalValue: '4.00',
        newValue: '5.25'
      });
      assert.equal(DraftStateManager.getTierDraftCount(), 1);

      const reverted = DraftStateManager.stageTierChange({
        tierCode: 'TIER_A',
        originalValue: '4.00',
        newValue: '4.00'
      });
      assert.equal(reverted, false);
      assert.equal(DraftStateManager.getTierDraftCount(), 0);
      assert.equal(DraftStateManager.isDirty(), false);
    });

    it('rejects missing tierCode or non-numeric tier prices', () => {
      assert.equal(DraftStateManager.stageTierChange({ tierCode: '', originalValue: '4.00', newValue: '5.00' }), false);
      assert.equal(DraftStateManager.stageTierChange({ tierCode: 'TIER_A', originalValue: '4.00', newValue: 'abc' }), false);
      assert.equal(DraftStateManager.stageTierChange({ tierCode: 'TIER_A', originalValue: NaN, newValue: '5.00' }), false);
      assert.equal(DraftStateManager.getTierDraftCount(), 0);
    });

    it('reverts a single drafted rate tier and discards all drafts across both maps', () => {
      DraftStateManager.stageTierChange({
        tierCode: 'TIER_A',
        originalValue: '4.00',
        newValue: '5.00'
      });
      DraftStateManager.stageTierChange({
        tierCode: 'TIER_B',
        originalValue: '4.25',
        newValue: '5.25'
      });
      assert.equal(DraftStateManager.getTierDraftCount(), 2);

      assert.equal(DraftStateManager.revertTier('tier_a'), true);
      assert.equal(DraftStateManager.getTierDraftCount(), 1);
      assert.equal(DraftStateManager.revertTier('TIER_UNKNOWN'), false);

      DraftStateManager.stageCellChange('Midtown / W. 39th St', 'Adult One-Way', '13.25', '14.00');
      assert.equal(DraftStateManager.getDraftCount(), 2);

      assert.equal(DraftStateManager.discardAll(), true);
      assert.equal(DraftStateManager.getTierDraftCount(), 0);
      assert.equal(DraftStateManager.getDraftCount(), 0);
      assert.equal(DraftStateManager.isDirty(), false);
    });

    it('synchronizes modal row, matrix cells, revert button, counters, and error banner in DOM', () => {
      const makeClassList = (initial = []) => {
        const set = new Set(initial);
        return {
          add: (...names) => names.forEach((n) => set.add(n)),
          remove: (...names) => names.forEach((n) => set.delete(n)),
          contains: (name) => set.has(name)
        };
      };

      const rowClasses = makeClassList();
      const updateCellClasses = makeClassList(['rate-tier-update-cell']);
      const inputClasses = makeClassList(['rate-tier-price-input']);
      const feedbackEl = { textContent: '', hidden: false };
      let revertBtn = null;

      const inputGroup = {
        querySelector: (sel) => (sel === '.rate-tier-revert-btn' ? revertBtn : null),
        appendChild: (el) => {
          revertBtn = el;
        }
      };

      const updateCell = {
        classList: updateCellClasses,
        querySelector: (sel) => {
          if (sel === '.rate-tier-input-feedback') return feedbackEl;
          if (sel === '.rate-tier-revert-btn') return revertBtn;
          return null;
        }
      };

      const row = {
        dataset: { tierCode: 'TIER_A' },
        classList: rowClasses,
        querySelector: () => ({ textContent: 'Tier A' })
      };

      const tierInput = {
        value: '4.00',
        dataset: {
          tierCode: 'TIER_A',
          tierName: 'Tier A',
          originalPrice: '4.00',
          value: '4.00',
          affectedCount: '2'
        },
        classList: inputClasses,
        closest: (sel) => {
          if (sel === 'tr') return row;
          if (sel === 'td') return updateCell;
          if (sel === '.input-group') return inputGroup;
          return null;
        }
      };

      const matrixCellClasses = makeClassList(['fare-cell-container']);
      const matrixSpan = {
        textContent: '$4.00',
        classList: { add: () => {}, remove: () => {}, contains: () => false }
      };
      const matrixCell = {
        dataset: {
          rowKey: 'Zone A',
          colKey: 'Zone A',
          tierCode: 'TIER_A',
          originalPrice: '4.00',
          value: '4.00'
        },
        classList: matrixCellClasses,
        querySelector: (sel) => (sel === '.fare-cell-value' ? matrixSpan : null)
      };

      const counterBadge = { textContent: '0' };
      const modalCounterBadge = { textContent: '0' };
      const discardBtn = { disabled: true };
      const saveBtn = { disabled: true };
      const modalFeedback = { hidden: false };

      globalThis.document = {
        querySelectorAll: (sel) => {
          if (sel === '.rate-tier-price-input') return [tierInput];
          if (sel === 'td.fare-cell-container[data-tier-code]') return [matrixCell];
          return [];
        },
        querySelector: (sel) => {
          if (sel === '.fare-matrix-table') {
            return { dataset: { tenant: 'METRA', filterValue: 'ONEWAY' } };
          }
          return null;
        },
        getElementById: (id) => {
          if (id === 'changesCounter') return counterBadge;
          if (id === 'modalChangesCounter') return modalCounterBadge;
          if (id === 'discardDraftsBtn') return discardBtn;
          if (id === 'saveChangesBtn') return saveBtn;
          if (id === 'rateTierModalFeedback') return modalFeedback;
          return null;
        },
        createElement: () => ({
          type: '',
          className: '',
          innerHTML: '',
          title: '',
          setAttribute: () => {},
          addEventListener: () => {},
          remove: () => {
            revertBtn = null;
          }
        })
      };

      DraftStateManager.stageTierChange({
        tierCode: 'TIER_A',
        displayName: 'Tier A',
        originalValue: '4.00',
        newValue: '5.75',
        affectedCount: 2,
        inputElement: tierInput
      });

      assert.equal(tierInput.value, '5.75');
      assert.equal(rowClasses.contains('tier-row-draft'), true);
      assert.equal(updateCellClasses.contains('table-warning'), true);
      assert.equal(updateCellClasses.contains('cell-draft'), true);
      assert.notEqual(revertBtn, null);
      assert.equal(revertBtn.title, 'Revert to $4.00');

      assert.equal(matrixCell.dataset.value, '5.75');
      assert.equal(matrixSpan.textContent, '$5.75');
      assert.equal(matrixCellClasses.contains('table-warning'), true);
      assert.equal(matrixCellClasses.contains('cell-draft'), true);

      assert.equal(counterBadge.textContent, '1');
      assert.equal(modalCounterBadge.textContent, '1');
      assert.equal(discardBtn.disabled, false);
      assert.equal(saveBtn.disabled, false);

      DraftStateManager.revertTier('TIER_A');

      assert.equal(tierInput.value, '4.00');
      assert.equal(rowClasses.contains('tier-row-draft'), false);
      assert.equal(updateCellClasses.contains('table-warning'), false);
      assert.equal(updateCellClasses.contains('cell-draft'), false);
      assert.equal(revertBtn, null);
      assert.equal(modalFeedback.hidden, true);

      assert.equal(matrixCell.dataset.value, '4.00');
      assert.equal(matrixSpan.textContent, '$4.00');
      assert.equal(matrixCellClasses.contains('table-warning'), false);
      assert.equal(matrixCellClasses.contains('cell-draft'), false);

      assert.equal(counterBadge.textContent, '0');
      assert.equal(modalCounterBadge.textContent, '0');
      assert.equal(discardBtn.disabled, true);
      assert.equal(saveBtn.disabled, true);
    });

    it('creates and edits an in-memory tier, then reverts it without affecting the count twice', () => {
      delete globalThis.document;

      assert.equal(DraftStateManager.stageCreatedTier({
        tierCode: 'TIER_D',
        displayName: 'Peak Tier',
        newValue: '6.75',
        pairs: [{ rowKey: 'Zone A', colKey: 'Zone B' }]
      }), true);

      assert.equal(DraftStateManager.getCreatedTierCount(), 1);
      assert.equal(DraftStateManager.getDraftCount(), 1);
      assert.equal(DraftStateManager.hasCreatedTier('tier_d'), true);

      const [createdTier] = DraftStateManager.getPendingCreatedTiers();
      assert.equal(createdTier.tierCode, 'TIER_D');
      assert.equal(createdTier.displayName, 'Peak Tier');
      assert.equal(createdTier.newValue, '6.75');
      assert.equal(createdTier.assignments.length, 1);

      assert.equal(DraftStateManager.stageTierChange({
        tierCode: 'TIER_D',
        newValue: '7.25'
      }), true);
      assert.equal(DraftStateManager.getPendingCreatedTiers()[0].newValue, '7.25');

      assert.equal(DraftStateManager.revertTier('TIER_D'), true);
      assert.equal(DraftStateManager.revertTier('TIER_D'), false);
      assert.equal(DraftStateManager.getCreatedTierCount(), 0);
      assert.equal(DraftStateManager.getDraftCount(), 0);
      assert.equal(DraftStateManager.isDirty(), false);
    });

    it('rejects invalid created tiers and transfers a zone pair between created tiers', () => {
      delete globalThis.document;

      assert.equal(DraftStateManager.stageCreatedTier({
        tierCode: 'TIER_D', newValue: '0', pairs: [{ rowKey: 'A', colKey: 'B' }]
      }), false);
      assert.equal(DraftStateManager.stageCreatedTier({
        tierCode: 'TIER_D', newValue: '5.00', pairs: []
      }), false);

      assert.equal(DraftStateManager.stageCreatedTier({
        tierCode: 'TIER_D', newValue: '5.00', pairs: [{ rowKey: 'A', colKey: 'B' }]
      }), true);
      assert.equal(DraftStateManager.stageCreatedTier({
        tierCode: 'TIER_E', newValue: '6.00', pairs: [{ rowKey: 'A', colKey: 'B' }]
      }), true);

      assert.equal(DraftStateManager.hasCreatedTier('TIER_D'), false);
      assert.equal(DraftStateManager.hasCreatedTier('TIER_E'), true);
      assert.equal(DraftStateManager.getCreatedTierCount(), 1);

      const [tierE] = DraftStateManager.getPendingCreatedTiers();
      assert.equal(tierE.assignments.length, 1);
      assert.equal(tierE.assignments[0].rowKey, 'A');
      assert.equal(tierE.assignments[0].colKey, 'B');

      assert.equal(DraftStateManager.discardAll(), true);
      assert.equal(DraftStateManager.getCreatedTierCount(), 0);
      assert.equal(DraftStateManager.isDirty(), false);
    });
  });
});