import { useState } from 'react';
import Button from '@mui/material/Button';
import IconButton from '@mui/material/IconButton';
import Tooltip from '@mui/material/Tooltip';
import ContentCopyIcon from '@mui/icons-material/ContentCopy';
import CheckIcon from '@mui/icons-material/Check';
import { useTranslation } from 'react-i18next';

interface CopyButtonProps {
  text: string;
  /** Accessible name, e.g. "Copy token". */
  label?: string;
  variant?: 'icon' | 'button';
  /** E.g. while the text to copy is still loading. */
  disabled?: boolean;
  colorScheme?: 'light' | 'dark';
}

async function writeClipboard(text: string): Promise<boolean> {
  try {
    await navigator.clipboard.writeText(text);
    return true;
  } catch {
    return false;
  }
}

export function CopyButton({ text, label: labelProp, variant = 'icon', disabled = false, colorScheme }: CopyButtonProps) {
  const { t } = useTranslation();
  const label = labelProp ?? t('common.copy.toClipboard');
  const [state, setState] = useState<'idle' | 'copied' | 'failed'>('idle');

  const handleClick = async () => {
    const ok = await writeClipboard(text);
    setState(ok ? 'copied' : 'failed');
    window.setTimeout(() => setState('idle'), 2000);
  };

  const popperScope: Record<string, string> = colorScheme ? { 'data-mui-color-scheme': colorScheme } : {};

  const status = state === 'copied' ? t('common.copy.copied') : state === 'failed' ? t('common.copy.failed') : label;

  if (variant === 'button') {
    return (
      <Button
        onClick={handleClick}
        disabled={disabled}
        size="small"
        variant="outlined"
        startIcon={state === 'copied' ? <CheckIcon /> : <ContentCopyIcon />}
        aria-label={label}
      >
        <span aria-live="polite">{state === 'copied' ? t('common.copy.copied') : t('common.copy.copy')}</span>
      </Button>
    );
  }
  if (disabled) {
    // A disabled button fires no events, so it gets no tooltip.
    return (
      <IconButton aria-label={label} disabled size="small" color="inherit">
        <ContentCopyIcon fontSize="small" />
      </IconButton>
    );
  }
  return (
    <Tooltip title={status} slotProps={{ popper: popperScope }}>
      <IconButton aria-label={label} onClick={handleClick} size="small" color="inherit">
        {state === 'copied' ? <CheckIcon fontSize="small" /> : <ContentCopyIcon fontSize="small" />}
      </IconButton>
    </Tooltip>
  );
}
