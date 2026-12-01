import { describe, it, beforeEach } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const DraftStateManager = require('../../main/resources/static/js/draft-manager.js');
const {
  collectReviewEntries,
  renderReviewTable,
  buildDraftPayload
} = require('../../main/resources/static/js/rate-review.js');

function buildMatrixCell({ rowKey, colKey, status = 'ACTIVE', tierCode = null, originalPrice = '4.00' }) {
  return {
    dataset: {
      rowKey,
      colKey,
      status,
      tierCode,
      originalPrice,
      value: originalPrice
    }
  };
}

describe('RateReviewModal Zonal & O-D Diff Expansion Tests', () => {
  beforeEach(() => {
    delete globalThis.document;
    DraftStateManager.discardAll();
  });

  it('expands drafted zonal rate tiers across matching active matrix cells in collectReviewEntries', () => {
    const cells = [
      buildMatrixCell({ rowKey: 'Zone A', colKey: 'Zone A', tierCode: 'TIER_A', originalPrice: '4.00' }),
      buildMatrixCell({ rowKey: 'Zone B', colKey: 'Zone B', tierCode: 'TIER_A', originalPrice: '4.00' }),
      buildMatrixCell({ rowKey: 'Zone A', colKey: 'Zone B', tierCode: 'TIER_B', originalPrice: '4.25' }),
      buildMatrixCell({ rowKey: 'Zone C', colKey: 'Zone C', status: 'NOT_SOLD', tierCode: 'TIER_A', originalPrice: '4.00' })
    ];

    globalThis.document = {
      querySelector: (sel) => {
        if (sel === '.fare-matrix-table') {
          return {
            dataset: { tenant: 'METRA', gridMode: 'ZONAL', filterValue: 'ONEWAY' },
            querySelectorAll: () => cells
          };
        }
        return null;
      },
      querySelectorAll: () => [],
      getElementById: () => null
    };

    DraftStateManager.stageTierChange({
      tierCode: 'TIER_A',
      displayName: 'Tier A',
      originalValue: '4.00',
      newValue: '5.50',
      affectedCount: 2
    });

    const entries = collectReviewEntries(DraftStateManager);
    assert.equal(entries.length, 2);
    assert.deepEqual(
      entries.map((e) => ({
        product: e.product,
        origin: e.origin,
        destination: e.destination,
        originalValue: e.originalValue,
        newValue: e.newValue,
        tierCode: e.tierCode
      })),
      [
        {
          product: 'ONEWAY',
          origin: 'Zone A',
          destination: 'Zone A',
          originalValue: '4.00',
          newValue: '5.50',
          tierCode: 'TIER_A'
        },
        {
          product: 'ONEWAY',
          origin: 'Zone B',
          destination: 'Zone B',
          originalValue: '4.00',
          newValue: '5.50',
          tierCode: 'TIER_A'
        }
      ]
    );
  });

  it('renders zonal headers and 5-column diff rows with amber highlight on New Rate', () => {
    const headers = [
      { textContent: '' },
      { textContent: '' },
      { textContent: '' },
      { textContent: '' },
      { textContent: '' }
    ];
    const renderedRows = [];
    const tableBody = {
      replaceChildren: () => {
        renderedRows.length = 0;
      },
      appendChild: (tr) => {
        renderedRows.push(tr);
      }
    };
    const changeCount = { textContent: '0' };

    globalThis.document = {
      querySelector: (sel) => {
        if (sel === '.fare-matrix-table') {
          return { dataset: { tenant: 'METRA', gridMode: 'ZONAL', filterValue: 'ONEWAY' } };
        }
        return null;
      },
      querySelectorAll: (sel) => (sel === '#rateReviewModal thead th' ? headers : []),
      getElementById: (id) => {
        if (id === 'rateReviewTableBody') return tableBody;
        if (id === 'rateReviewChangeCount') return changeCount;
        return null;
      },
      createElement: () => {
        const children = [];
        const classes = new Set();
        return {
          textContent: '',
          children,
          classList: {
            add: (...names) => names.forEach((n) => classes.add(n)),
            contains: (name) => classes.has(name)
          },
          appendChild: (child) => children.push(child)
        };
      }
    };

    renderReviewTable([
      {
        gridMode: 'ZONAL',
        product: 'ONEWAY',
        origin: 'Zone A',
        destination: 'Zone B',
        originalValue: '4.25',
        newValue: '6.00'
      }
    ]);

    assert.deepEqual(
      headers.map((h) => h.textContent),
      ['Product', 'Origin Zone', 'Destination Zone', 'Original Rate', 'New Rate']
    );
    assert.equal(changeCount.textContent, '1');
    assert.equal(renderedRows.length, 1);

    const cells = renderedRows[0].children;
    assert.deepEqual(
      cells.map((c) => c.textContent),
      ['ONEWAY', 'Zone A', 'Zone B', '$4.25', '$6.00']
    );
    assert.equal(cells[4].classList.contains('table-warning'), true);
    assert.equal(cells[4].classList.contains('cell-draft'), true);
  });

  it('builds valid GLOBAL_TIER FareChangeRequest payloads and rejects invalid zonal entries', () => {
    globalThis.document = {
      querySelector: (sel) => {
        if (sel === '.fare-matrix-table') {
          return { dataset: { tenant: 'METRA', gridMode: 'ZONAL', filterValue: 'ONEWAY' } };
        }
        return null;
      },
      querySelectorAll: () => [],
      getElementById: () => null
    };

    const payload = buildDraftPayload([
      {
        gridMode: 'ZONAL',
        origin: 'Zone A',
        destination: 'Zone A',
        tierCode: 'tier_a',
        newValue: '5.50'
      }
    ]);

    assert.deepEqual(payload, [
      {
        tenantCode: 'METRA',
        gridMode: 'ZONAL',
        originIdentifier: 'Zone A',
        destIdentifier: 'Zone A',
        productCode: 'ONEWAY',
        newPrice: 5.5,
        targetStatus: 'ACTIVE',
        actionType: 'GLOBAL_TIER',
        tierCode: 'TIER_A'
      }
    ]);

    assert.throws(
      () => buildDraftPayload([]),
      /No active zone cells were found/
    );

    assert.throws(
      () =>
        buildDraftPayload([
          {
            gridMode: 'ZONAL',
            origin: 'Zone A',
            destination: 'Zone A',
            tierCode: 'TIER_A',
            newValue: '0.00'
          }
        ]),
      /invalid information/
    );
  });
});