import { describe, expect, it } from 'vitest';
import { de } from './de';
import { en } from './en';

type Tree = { [key: string]: string | Tree };

function flatten(tree: Tree, prefix = ''): Record<string, string> {
  return Object.entries(tree).reduce<Record<string, string>>((acc, [key, value]) => {
    const path = prefix ? `${prefix}.${key}` : key;
    return typeof value === 'string' ? { ...acc, [path]: value } : { ...acc, ...flatten(value, path) };
  }, {});
}

const placeholders = (text: string) => [...text.matchAll(/{{\s*(\w+)\s*}}/g)].map((m) => m[1]).sort();
const tags = (text: string) => [...text.matchAll(/<\/?(\w+)\s*\/?>/g)].map((m) => m[0]).sort();

const english = flatten(en as unknown as Tree);
const german = flatten(de as unknown as Tree);

describe('translation resources', () => {
  it('have exactly the same keys in en and de', () => {
    expect(Object.keys(german).sort()).toEqual(Object.keys(english).sort());
  });

  it('have no empty strings', () => {
    for (const [key, value] of [...Object.entries(english), ...Object.entries(german)]) {
      expect(value.trim(), key).not.toBe('');
    }
  });

  it('use the same placeholders and markup tags in both languages', () => {
    for (const [key, value] of Object.entries(english)) {
      expect(placeholders(german[key]), key).toEqual(placeholders(value));
      expect(tags(german[key]), key).toEqual(tags(value));
    }
  });
});
