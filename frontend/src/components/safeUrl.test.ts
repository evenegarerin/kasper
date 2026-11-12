import { describe, expect, it } from 'vitest';
import { safeHref } from './safeUrl';

describe('safeHref', () => {
  it.each(['https://osv.dev/vulnerability/GHSA-1', 'http://localhost:5173/hook/v1/script.sh'])('keeps %s', (url) => {
    expect(safeHref(url)).toBe(url);
  });

  it.each(['javascript:alert(1)', ' JavaScript:alert(1)', 'data:text/html,<b>x</b>', 'vbscript:x', 'file:///etc/passwd', '/relative', 'not a url', '', null, undefined])(
    'rejects %s',
    (url) => {
      expect(safeHref(url)).toBeNull();
    },
  );
});
