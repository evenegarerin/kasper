import { useId } from 'react';
import Box from '@mui/material/Box';
import type { Language } from './index';

interface FlagProps {
  language: Language;
  label?: string;
  width?: number;
}

function UnionJack() {
  const clipId = `union-jack-${useId().replace(/[^a-zA-Z0-9_-]/g, '')}`;
  return (
    <>
      <clipPath id={clipId}>
        <path d="M30,15 h30 v15 z v15 h-30 z h-30 v-15 z v-15 h30 z" />
      </clipPath>
      <rect width="60" height="30" fill="#012169" />
      <path d="M0,0 L60,30 M60,0 L0,30" stroke="#FFFFFF" strokeWidth="6" />
      <path d="M0,0 L60,30 M60,0 L0,30" clipPath={`url(#${clipId})`} stroke="#C8102E" strokeWidth="4" />
      <path d="M30,0 v30 M0,15 h60" stroke="#FFFFFF" strokeWidth="10" />
      <path d="M30,0 v30 M0,15 h60" stroke="#C8102E" strokeWidth="6" />
    </>
  );
}

function GermanFlag() {
  return (
    <>
      <rect width="5" height="1" y="0" fill="#000000" />
      <rect width="5" height="1" y="1" fill="#DD0000" />
      <rect width="5" height="1" y="2" fill="#FFCE00" />
    </>
  );
}

const VIEW_BOX: Record<Language, string> = { en: '0 0 60 30', de: '0 0 5 3' };

export function Flag({ language, label, width = 20 }: FlagProps) {
  const labelled = label !== undefined;
  return (
    <Box
      component="span"
      role={labelled ? 'img' : undefined}
      aria-label={label}
      aria-hidden={labelled ? undefined : 'true'}
      sx={{
        width,
        height: Math.round((width * 2) / 3),
        flexShrink: 0,
        display: 'inline-block',
        overflow: 'hidden',
        borderRadius: '3px',
        outline: '1px solid rgb(14 23 38 / 0.16)',
        outlineOffset: '-1px',
      }}
    >
      <Box
        component="svg"
        viewBox={VIEW_BOX[language]}
        preserveAspectRatio="xMidYMid slice"
        focusable="false"
        aria-hidden="true"
        sx={{ display: 'block', width: '100%', height: '100%' }}
      >
        {language === 'en' ? <UnionJack /> : <GermanFlag />}
      </Box>
    </Box>
  );
}
