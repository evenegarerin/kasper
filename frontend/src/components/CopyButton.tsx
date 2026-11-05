import { useState } from 'react';
import Button from '@mui/material/Button';
import IconButton from '@mui/material/IconButton';
import Tooltip from '@mui/material/Tooltip';
import ContentCopyIcon from '@mui/icons-material/ContentCopy';
import CheckIcon from '@mui/icons-material/Check';

interface CopyButtonProps {
  text: string;
  /** Accessible name, e.g. "Copy token". */
  label?: string;
  variant?: 'icon' | 'button';
}

async function writeClipboard(text: string): Promise<boolean> {
  try {
    await navigator.clipboard.writeText(text);
    return true;
  } catch {
    return false;
  }
}

export function CopyButton({ text, label = 'Copy to clipboard', variant = 'icon' }: CopyButtonProps) {
  const [state, setState] = useState<'idle' | 'copied' | 'failed'>('idle');

  const handleClick = async () => {
    const ok = await writeClipboard(text);
    setState(ok ? 'copied' : 'failed');
    window.setTimeout(() => setState('idle'), 2000);
  };

  const status = state === 'copied' ? 'Copied' : state === 'failed' ? 'Copy failed, select the text instead' : label;

  if (variant === 'button') {
    return (
      <Button
        onClick={handleClick}
        size="small"
        variant="outlined"
        startIcon={state === 'copied' ? <CheckIcon /> : <ContentCopyIcon />}
        aria-label={label}
      >
        <span aria-live="polite">{state === 'copied' ? 'Copied' : 'Copy'}</span>
      </Button>
    );
  }
  return (
    <Tooltip title={status}>
      <IconButton aria-label={label} onClick={handleClick} size="small" color="inherit">
        {state === 'copied' ? <CheckIcon fontSize="small" /> : <ContentCopyIcon fontSize="small" />}
      </IconButton>
    </Tooltip>
  );
}
