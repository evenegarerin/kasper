const DEFAULT_BREAK_AFTER = '/:.@-';

function escapeForCharClass(chars: string) {
  return chars.replace(/[\\\]^-]/g, '\\$&');
}

export interface BreakableTextProps {
  text: string;
  breakAfter?: string;
}

export function BreakableText({ text, breakAfter = DEFAULT_BREAK_AFTER }: BreakableTextProps) {
  if (!breakAfter) return <>{text}</>;
  const cls = `[${escapeForCharClass(breakAfter)}]`;
  const parts = text.split(new RegExp(`(?<=${cls})(?!${cls})`));
  return <>{parts.flatMap((part, i) => (i === 0 ? [part] : [<wbr key={i} />, part]))}</>;
}
