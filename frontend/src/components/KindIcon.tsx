import type { SvgIconProps } from '@mui/material/SvgIcon';
import CategoryOutlinedIcon from '@mui/icons-material/CategoryOutlined';
import Inventory2OutlinedIcon from '@mui/icons-material/Inventory2Outlined';
import MemoryOutlinedIcon from '@mui/icons-material/MemoryOutlined';
import ViewInArOutlinedIcon from '@mui/icons-material/ViewInArOutlined';
import { kindLabel } from '../features/repos/technology';
import { useTranslation } from 'react-i18next';

export interface KindIconProps extends Omit<SvgIconProps, 'titleAccess'> {
  /** Technology kind: package | container-image | runtime, or any unknown string. */
  kind: string;
  /** When true, the icon is announced as the kind ("Container image"); otherwise it's decorative. */
  labelled?: boolean;
}

/** Package = box, container image = cube, runtime = chip, unknown = shapes. */
export function KindIcon({ kind, labelled = false, ...props }: KindIconProps) {
  useTranslation();
  const a11y = labelled ? { titleAccess: kindLabel(kind) } : { 'aria-hidden': true as const };
  switch (kind) {
    case 'package':
      return <Inventory2OutlinedIcon {...a11y} {...props} />;
    case 'container-image':
      return <ViewInArOutlinedIcon {...a11y} {...props} />;
    case 'runtime':
      return <MemoryOutlinedIcon {...a11y} {...props} />;
    default:
      return <CategoryOutlinedIcon {...a11y} {...props} />;
  }
}
