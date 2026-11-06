import type { ReactNode } from 'react';
import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { BreakableText } from './BreakableText';
import { BreakableUrl } from './PageHeader';

function renderIn(ui: ReactNode) {
  return render(<span data-testid="host">{ui}</span>).getByTestId('host');
}

describe('BreakableText', () => {
  it('renders the full text with <wbr> after each separator', () => {
    const host = renderIn(<BreakableText text="org.apache.logging.log4j:log4j-core" />);
    expect(host).toHaveTextContent(/^org\.apache\.logging\.log4j:log4j-core$/);
    expect(host.innerHTML).toBe('org.<wbr>apache.<wbr>logging.<wbr>log4j:<wbr>log4j-<wbr>core');
  });

  it('keeps the name findable as one text', () => {
    renderIn(<BreakableText text="@types/node" />);
    expect(screen.getByText('@types/node')).toBeInTheDocument();
  });

  it('breaks only after the last character of a separator run, and not at the end', () => {
    const host = renderIn(<BreakableText text="https://example.com/a/" />);
    expect(host.innerHTML).toBe('https://<wbr>example.<wbr>com/<wbr>a/');
  });

  it('accepts custom break characters', () => {
    const host = renderIn(<BreakableText text="a.b/c-d" breakAfter="/" />);
    expect(host.innerHTML).toBe('a.b/<wbr>c-d');
  });

  it('leaves text without separators untouched', () => {
    expect(renderIn(<BreakableText text="lodash" />).innerHTML).toBe('lodash');
  });
});

describe('BreakableUrl', () => {
  it('breaks after slashes only', () => {
    const host = renderIn(<BreakableUrl url="git@github.com:acme/web-app.git" />);
    expect(host.innerHTML).toBe('git@github.com:acme/<wbr>web-app.git');
  });
});
