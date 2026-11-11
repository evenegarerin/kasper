import { createElement, Fragment, type ReactNode } from 'react';
import { refractor } from 'refractor/core';
import bash from 'refractor/bash';
import Box from '@mui/material/Box';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import { fonts, tokens } from '../theme/theme';
import { CopyButton } from './CopyButton';
import { useTranslation } from 'react-i18next';

refractor.register(bash);
const bashCommand = refractor.languages.bash.function as { pattern: RegExp };
bashCommand.pattern = new RegExp(
  bashCommand.pattern.source.replace('(?:', '(?:b2sum|md5sum|sha(?:1|224|256|384|512)sum|'),
  bashCommand.pattern.flags,
);

export type CodeLanguage = 'bash';

interface CodeBlockProps {
  code: string;
  title?: string;
  copyLabel?: string;
  loading?: boolean;
  loadingLines?: number;
  lineMarkers?: Record<number, ReactNode>;
  language?: CodeLanguage;
}

type HighlightRoot = ReturnType<typeof refractor.highlight>;
type HighlightNode = HighlightRoot['children'][number];

function splitLines(nodes: HighlightNode[]): HighlightNode[][] {
  const lines: HighlightNode[][] = [[]];
  for (const node of nodes) {
    if (node.type === 'text') {
      node.value.split('\n').forEach((part, i) => {
        if (i > 0) lines.push([]);
        if (part) lines[lines.length - 1].push({ type: 'text', value: part });
      });
    } else if (node.type === 'element') {
      splitLines(node.children as HighlightNode[]).forEach((children, i) => {
        if (i > 0) lines.push([]);
        if (children.length) lines[lines.length - 1].push({ ...node, children: children as typeof node.children });
      });
    }
  }
  return lines;
}

function renderNode(node: HighlightNode, key: number): ReactNode {
  if (node.type === 'text') return node.value;
  if (node.type !== 'element') return null;
  const { className } = node.properties;
  return createElement(
    node.tagName,
    { key, className: Array.isArray(className) ? className.join(' ') : undefined },
    (node.children as HighlightNode[]).map(renderNode),
  );
}

function codeLines(code: string, language: CodeLanguage | undefined): ReactNode[] {
  if (!language) return code.split('\n');
  return splitLines(refractor.highlight(code, language).children).map((line) => line.map(renderNode));
}

function annotatedCode(code: string, lineMarkers: Record<number, ReactNode>, language: CodeLanguage | undefined) {
  const lines = codeLines(code, language);
  return lines.map((line, i) => (
    <Fragment key={i}>
      {language ? <span>{line}</span> : line}
      {lineMarkers[i]}
      {i < lines.length - 1 ? '\n' : null}
    </Fragment>
  ));
}

const syntax = {
  text: '#E6EDF3',
  keyword: '#FF7B72',
  string: '#A5D6FF',
  command: '#D2A8FF',
  constant: '#79C0FF',
  definition: '#FFA657',
  comment: '#8B949E',
} as const;
const tokenColors = {
  color: syntax.text,
  '& .token.keyword, & .token.operator, & .token.file-descriptor': { color: syntax.keyword },
  '& .token.function, & .token.function-name, & .token.builtin': { color: syntax.command },
  '& .token.string': { color: syntax.string },
  '& .token.variable, & .token.environment, & .token.number, & .token.boolean': { color: syntax.constant },
  '& .token.variable.assign-left, & .token.variable.for-or-select': { color: syntax.definition },
  '& .token.variable.parameter, & .token.punctuation': { color: syntax.text },
  '& .token.variable:has(> .token), & .token.variable:has(> .token) > .token.variable:is(:first-child, :last-child)':
    { color: syntax.text },
  '& .token.comment, & .token.shebang': { color: syntax.comment, fontStyle: 'italic' },
} as const;

export function CodeBlock({ code, title, copyLabel, loading = false, loadingLines = 6, lineMarkers, language }: CodeBlockProps) {
  const { t } = useTranslation();
  return (
    <Box
      data-mui-color-scheme="dark"
      sx={{
        colorScheme: 'dark',
        bgcolor: tokens.night,
        color: tokens.nightText,
        borderRadius: 2,
        border: 1,
        borderColor: tokens.nightRule,
        overflow: 'hidden',
      }}
    >
      <Stack
        direction="row"
        sx={{
          alignItems: 'center',
          justifyContent: 'space-between',
          px: 2,
          py: 0.5,
          borderBottom: 1,
          borderColor: tokens.nightRule,
          minHeight: 40,
        }}
      >
        <Typography component="span" sx={{ fontFamily: fonts.mono, fontSize: 12.5, color: tokens.nightMuted }}>
          {title ?? t('common.code.shell')}
        </Typography>
        <CopyButton text={code} label={copyLabel ?? t('common.copy.code')} disabled={loading} colorScheme="dark" />
      </Stack>
      {loading ? (
        <Box role="status" aria-label={title ? t('common.code.loadingTitled', { title }) : t('common.code.loading')} sx={{ p: 2 }}>
          {Array.from({ length: loadingLines }, (_, i) => (
            <Skeleton
              key={i}
              variant="text"
              width={i === 0 || i === loadingLines - 1 ? '12%' : `${[78, 64, 92, 70, 85][i % 5]}%`}
              sx={{ bgcolor: tokens.nightRule, fontSize: 13.5, lineHeight: 1.65 }}
            />
          ))}
        </Box>
      ) : (
        <Box
          component="pre"
          tabIndex={0}
          aria-label={title ? t('common.code.labelTitled', { title }) : t('common.code.label')}
          sx={{
            m: 0,
            p: 2,
            overflowX: 'auto',
            fontFamily: fonts.mono,
            fontSize: 13.5,
            lineHeight: 1.65,
            '&:focus-visible': { outline: `2px solid ${tokens.lamp}`, outlineOffset: -2 },
            ...(language ? tokenColors : {}),
          }}
        >
          <code>{lineMarkers || language ? annotatedCode(code, lineMarkers ?? {}, language) : code}</code>
        </Box>
      )}
    </Box>
  );
}

interface CodeLineMarkerProps {
  label: string;
  href?: string;
  ariaLabel?: string;
}

export function CodeLineMarker({ label, href, ariaLabel }: CodeLineMarkerProps) {
  return (
    <Box
      component={href ? 'a' : 'span'}
      href={href}
      aria-label={ariaLabel}
      aria-hidden={ariaLabel ? undefined : true}
      data-marker={label}
      sx={{
        display: 'inline-block',
        width: 0,
        overflow: 'visible',
        verticalAlign: 'super',
        lineHeight: 0,
        userSelect: 'none',
        textDecoration: 'none',
        color: tokens.lamp,
        '&::after': {
          content: 'attr(data-marker)',
          pl: '3px',
          fontFamily: fonts.mono,
          fontSize: 10.5,
          fontWeight: 700,
        },
        '&:hover::after': { textDecoration: 'underline' },
        '&:focus-visible': { outline: 'none' },
        '&:focus-visible::after': { outline: `2px solid ${tokens.lamp}`, outlineOffset: 1, borderRadius: '2px' },
      }}
    />
  );
}
