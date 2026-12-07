import { describe, expect, it } from 'vitest';
import { sevRank, shortSha } from './util';

describe('util', () => {
  it('trie les sévérités par criticité', () => {
    expect(sevRank('CRITICAL')).toBeLessThan(sevRank('LOW'));
  });
  it('raccourcit un SHA', () => {
    expect(shortSha('0123456789abcdef')).toBe('0123456');
  });
});
