import type { ReactNode } from 'react';
import { SectionCard } from '../../components/SectionCard';

interface SettingsSectionProps {
  id: string;
  title: string;
  description: ReactNode;
  icon?: ReactNode;
  action?: ReactNode;
  /** Edge-to-edge body for tables and lists. */
  disablePadding?: boolean;
  children: ReactNode;
}

/** A settings region: a SectionCard with an anchor id (e.g. /app/settings#tokens) that clears the sticky header. */
export function SettingsSection({ id, title, description, icon, action, disablePadding, children }: SettingsSectionProps) {
  return (
    <SectionCard
      id={id}
      title={title}
      description={description}
      icon={icon}
      action={action}
      disablePadding={disablePadding}
      sx={{ scrollMarginTop: 84 }}
    >
      {children}
    </SectionCard>
  );
}
