import type { SvgIconProps } from '@mui/material/SvgIcon';
import AppsOutlinedIcon from '@mui/icons-material/AppsOutlined';
import CategoryOutlinedIcon from '@mui/icons-material/CategoryOutlined';
import ComputerOutlinedIcon from '@mui/icons-material/ComputerOutlined';
import Inventory2OutlinedIcon from '@mui/icons-material/Inventory2Outlined';
import MemoryOutlinedIcon from '@mui/icons-material/MemoryOutlined';
import ViewInArOutlinedIcon from '@mui/icons-material/ViewInArOutlined';
import WidgetsOutlinedIcon from '@mui/icons-material/WidgetsOutlined';
import { kindLabel } from '../features/repos/technology';
import { useTranslation } from 'react-i18next';

export interface KindIconProps extends Omit<SvgIconProps, 'titleAccess'> {
  kind: string;
  labelled?: boolean;
}

export function KindIcon({ kind, labelled = false, ...props }: KindIconProps) {
  useTranslation();
  const a11y = labelled ? { titleAccess: kindLabel(kind) } : { 'aria-hidden': true as const };
  switch (kind) {
    case 'library':
      return <Inventory2OutlinedIcon {...a11y} {...props} />;
    case 'container':
      return <ViewInArOutlinedIcon {...a11y} {...props} />;
    case 'platform':
      return <MemoryOutlinedIcon {...a11y} {...props} />;
    case 'framework':
      return <WidgetsOutlinedIcon {...a11y} {...props} />;
    case 'application':
      return <AppsOutlinedIcon {...a11y} {...props} />;
    case 'operating-system':
      return <ComputerOutlinedIcon {...a11y} {...props} />;
    default:
      return <CategoryOutlinedIcon {...a11y} {...props} />;
  }
}
