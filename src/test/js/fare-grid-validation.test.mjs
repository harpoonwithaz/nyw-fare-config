import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import fareGrid from '../../main/resources/static/js/fare-grid.js';

const { validateFareInput, validateTierPriceInput } = fareGrid;

describe('Keystroke & Currency Validation Rules', () => {
  it('accepts standard positive currency values', () => {
    assert.equal(validateFareInput('14.00').valid, true);
    assert.equal(validateFareInput('13.25').normalized, '13.25');
    assert.equal(validateFareInput('0.01').valid, true);
    assert.equal(validateFareInput('0.00').valid, true);
  });

  it('normalizes whole numbers and single decimal places', () => {
    assert.equal(validateFareInput('14').normalized, '14.00');
    assert.equal(validateFareInput('14.5').normalized, '14.50');
    assert.equal(validateFareInput('0014.50').normalized, '14.50');
  });

  it('rejects negative numbers and symbols blocked by keystroke masking', () => {
    assert.equal(validateFareInput('-12.50').valid, false);
    assert.equal(validateFareInput('+14.00').valid, false);
    assert.equal(validateFareInput('$14.00').valid, false);
  });

  it('rejects letters and scientific notation', () => {
    assert.equal(validateFareInput('abc').valid, false);
    assert.equal(validateFareInput('14e2').valid, false);
    assert.equal(validateFareInput('14.00a').valid, false);
  });

  it('rejects values exceeding two decimal places', () => {
    assert.equal(validateFareInput('13.999').valid, false);
    assert.equal(validateFareInput('14.555').valid, false);
  });

  it('rejects empty or whitespace-only inputs', () => {
    assert.equal(validateFareInput('').valid, false);
    assert.equal(validateFareInput('   ').valid, false);
  });

  it('rejects amounts above the system maximum', () => {
    assert.equal(validateFareInput('10000.00').valid, false);
  });
});

describe('Rate Tier Modal Currency Validation Rules', () => {
  it('accepts strictly positive currency values up to $9999.99', () => {
    assert.equal(validateTierPriceInput('0.01').valid, true);
    assert.equal(validateTierPriceInput('5.5').normalized, '5.50');
    assert.equal(validateTierPriceInput('9999.99').valid, true);
  });

  it('rejects $0.00 for rate tiers while preserving error message', () => {
    const zeroResult = validateTierPriceInput('0.00');
    assert.equal(zeroResult.valid, false);
    assert.equal(zeroResult.reason, 'Tier price must be greater than $0.00.');
    assert.equal(validateTierPriceInput('0').valid, false);
  });

  it('rejects blank, negative, non-numeric, excessive decimals, and out-of-range tier prices', () => {
    assert.equal(validateTierPriceInput('').valid, false);
    assert.equal(validateTierPriceInput('   ').valid, false);
    assert.equal(validateTierPriceInput('-3.50').valid, false);
    assert.equal(validateTierPriceInput('abc').valid, false);
    assert.equal(validateTierPriceInput('4.999').valid, false);
    assert.equal(validateTierPriceInput('10000.00').valid, false);
  });
});