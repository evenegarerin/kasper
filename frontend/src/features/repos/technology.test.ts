import { describe, expect, it } from 'vitest';
import type { Component } from '../../api/types';
import { filterComponents, kindLabel, matchesSearch } from './technology';

const component = (overrides: Partial<Component>): Component => ({
  id: 1,
  type: 'library',
  group: null,
  name: 'checkout',
  fullName: 'actions/checkout',
  version: null,
  purl: null,
  ecosystem: 'GitHub Actions',
  direct: true,
  location: null,
  advisories: [],
  eol: null,
  ...overrides,
});

describe('matchesSearch', () => {
  it('searches components without a version', () => {
    const c = component({});
    expect(matchesSearch(c, 'checkout')).toBe(true);
    expect(matchesSearch(c, 'github')).toBe(true);
    expect(matchesSearch(c, '4.1')).toBe(false);
  });

  it('matches the full name including the group', () => {
    const c = component({ group: '@babel', name: 'core', fullName: '@babel/core', version: '7.24.0', ecosystem: 'npm' });
    expect(matchesSearch(c, '@babel/co')).toBe(true);
    expect(matchesSearch(c, '7.24')).toBe(true);
  });
});

describe('filterComponents', () => {
  it('filters by type and sorts components without a version', () => {
    const nodes = [
      component({ id: 1 }),
      component({ id: 2, version: '4.1.2' }),
      component({ id: 3, fullName: 'actions/cache', name: 'cache' }),
      component({ id: 4, type: 'platform', fullName: 'nodejs', name: 'nodejs', ecosystem: 'runtime' }),
    ];
    const rows = filterComponents(nodes, { kind: 'library', onlyFindings: false, query: 'actions' });
    expect(rows.map((r) => r.id)).toEqual([3, 2, 1]);
  });
});

describe('kindLabel', () => {
  it('labels known types and capitalises unknown ones', () => {
    expect(kindLabel('library')).toBe('Library');
    expect(kindLabel('container')).toBe('Container image');
    expect(kindLabel('platform')).toBe('Runtime');
    expect(kindLabel('operating-system')).toBe('Operating system');
    expect(kindLabel('firmware')).toBe('Firmware');
  });
});
