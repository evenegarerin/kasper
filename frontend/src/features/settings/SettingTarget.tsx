import { useEffect, useRef, type ReactNode } from 'react';
import Box from '@mui/material/Box';
import type { SxProps, Theme } from '@mui/material/styles';
import { settingTargetId } from './settingsIndex';
import { useSettingsTarget } from './settingsTarget';

function prefersReducedMotion(): boolean {
  return typeof window.matchMedia === 'function' && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

const FOCUSABLE = 'button, input, select, textarea, [role="combobox"], [role="switch"], [href], [tabindex]:not([tabindex="-1"])';

function firstFocusable(container: HTMLElement): HTMLElement | undefined {
  return Array.from(container.querySelectorAll<HTMLElement>(FOCUSABLE)).find(
    (element) => element.tabIndex >= 0 && !element.matches(':disabled') && element.getAttribute('aria-hidden') !== 'true',
  );
}

interface SettingTargetProps {
  id: string;
  children: ReactNode;
  inset?: boolean;
  sx?: SxProps<Theme>;
}

export function SettingTarget({ id, children, inset = false, sx }: SettingTargetProps) {
  const ref = useRef<HTMLDivElement>(null);
  const { jump, highlighted, reached } = useSettingsTarget();
  const active = highlighted === id;

  useEffect(() => {
    const element = ref.current;
    if (!jump || jump.id !== id || !element) return;
    element.scrollIntoView?.({ block: 'center', behavior: prefersReducedMotion() ? 'auto' : 'smooth' });
    (firstFocusable(element) ?? element).focus({ preventScroll: true });
    reached(jump);
  }, [jump, id, reached]);

  return (
    <Box
      ref={ref}
      id={settingTargetId(id)}
      tabIndex={-1}
      data-highlighted={active ? 'true' : undefined}
      sx={[
        {
          borderRadius: inset ? 0 : 2,
          outline: '2px solid transparent',
          outlineOffset: inset ? -2 : 2,
          scrollMarginTop: 96,
          transition: 'outline-color 300ms ease-out, background-color 300ms ease-out',
        },
        active && { outlineColor: 'var(--mui-palette-primary-main)', bgcolor: 'background.subtle' },
        ...(Array.isArray(sx) ? sx : [sx]),
      ]}
    >
      {children}
    </Box>
  );
}
