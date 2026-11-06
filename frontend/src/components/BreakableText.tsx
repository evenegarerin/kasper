/** Default break characters for package coordinates and URLs, e.g. `org.apache.logging.log4j:log4j-core`. */
const DEFAULT_BREAK_AFTER = '/:.@-';

function escapeForCharClass(chars: string) {
  return chars.replace(/[\\\]^-]/g, '\\$&');
}

export interface BreakableTextProps {
  text: string;
  /** Characters after which the line may break. A run of them (like `://`) only breaks after its last character. */
  breakAfter?: string;
}

/**
 * Text with `<wbr>` line-break opportunities after separator characters, so long names wrap at
 * `/ : . @ -` instead of mid-word. `<wbr>` adds no characters: copy, selection and the accessible
 * name stay the same.
 */
export function BreakableText({ text, breakAfter = DEFAULT_BREAK_AFTER }: BreakableTextProps) {
  if (!breakAfter) return <>{text}</>;
  const cls = `[${escapeForCharClass(breakAfter)}]`;
  const parts = text.split(new RegExp(`(?<=${cls})(?!${cls})`));
  return <>{parts.flatMap((part, i) => (i === 0 ? [part] : [<wbr key={i} />, part]))}</>;
}
