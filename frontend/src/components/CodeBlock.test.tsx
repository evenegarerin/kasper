import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { CodeBlock, CodeLineMarker } from './CodeBlock';

function codeElement() {
  const code = screen.getByLabelText('Code: test.sh').querySelector('code');
  if (!code) throw new Error('no <code> element');
  return code;
}

function token(code: HTMLElement, cls: string, text: string) {
  return Array.from(code.querySelectorAll(`.token.${cls}`)).find((el) => el.textContent === text);
}

describe('CodeBlock highlighting', () => {
  const script = ['if [ "$a" = 1 ]; then', '  echo "hi $USER" | sha256sum', 'fi # done'].join('\n');

  it('renders bash tokens as class names and keeps the text content intact', () => {
    render(<CodeBlock code={script} title="test.sh" language="bash" />);
    const code = codeElement();

    expect(code.textContent).toBe(script);
    expect(token(code, 'keyword', 'if')).toBeDefined();
    expect(token(code, 'keyword', 'fi')).toBeDefined();
    expect(token(code, 'builtin', 'echo')).toBeDefined();
    expect(token(code, 'function', 'sha256sum')).toBeDefined();
    expect(token(code, 'string', '"hi $USER"')).toBeDefined();
    expect(token(code, 'variable', '$a')).toBeDefined();
    expect(token(code, 'comment', '# done')).toBeDefined();
    expect(code.querySelector('[style]')).toBeNull();
  });

  it('leaves code unhighlighted without a language', () => {
    render(<CodeBlock code={script} title="test.sh" />);
    const code = codeElement();

    expect(code.textContent).toBe(script);
    expect(code.children).toHaveLength(0);
  });

  it('puts markers at the end of highlighted lines', () => {
    render(
      <CodeBlock
        code={script}
        title="test.sh"
        language="bash"
        lineMarkers={{ 1: <CodeLineMarker label="1" href="#fn-1" ariaLabel="Footnote 1" /> }}
      />,
    );
    const code = codeElement();

    expect(code.textContent).toBe(script);
    const marker = screen.getByRole('link', { name: 'Footnote 1' });
    expect(marker.previousSibling?.textContent).toBe(script.split('\n')[1]);
    expect(marker.nextSibling?.textContent).toBe('\n');
  });

  it('splits a token that spans lines so each line keeps its marker', () => {
    const multiline = 'echo "one\ntwo"\nexit 1';
    render(
      <CodeBlock
        code={multiline}
        title="test.sh"
        language="bash"
        lineMarkers={{ 0: <CodeLineMarker label="1" />, 1: <CodeLineMarker label="2" /> }}
      />,
    );
    const code = codeElement();

    expect(code.textContent).toBe(multiline);
    expect(code.querySelectorAll('[data-marker]')).toHaveLength(2);
    const halves = Array.from(code.querySelectorAll('.token.string')).map((el) => el.textContent);
    expect(halves).toEqual(['"one', 'two"']);
  });
});
