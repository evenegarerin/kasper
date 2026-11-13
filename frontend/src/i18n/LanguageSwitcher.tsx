import { useId, useState } from 'react';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import ListItemIcon from '@mui/material/ListItemIcon';
import ListItemText from '@mui/material/ListItemText';
import Menu from '@mui/material/Menu';
import MenuItem from '@mui/material/MenuItem';
import Tooltip from '@mui/material/Tooltip';
import CheckIcon from '@mui/icons-material/Check';
import { useTranslation } from 'react-i18next';
import { Flag } from './Flag';
import { changeLanguage, currentLanguage, LANGUAGES, type Language } from './index';

export function LanguageSwitcher() {
  const { t } = useTranslation();
  const menuId = useId();
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const language = currentLanguage();
  const label = t('common.language.label', { language: t(`common.language.names.${language}`) });

  const choose = (next: Language) => {
    setAnchor(null);
    if (next !== language) void changeLanguage(next);
  };

  return (
    <>
      <Tooltip title={label}>
        <Button
          aria-label={label}
          aria-controls={anchor ? menuId : undefined}
          aria-haspopup="true"
          aria-expanded={anchor ? 'true' : undefined}
          onClick={(e) => setAnchor(e.currentTarget)}
          color="inherit"
          startIcon={<Flag language={language} label={t(`common.language.names.${language}`)} />}
          sx={{
            minWidth: 0,
            minHeight: 40,
            px: 1,
            gap: 0,
            fontSize: 13,
            fontWeight: 650,
            letterSpacing: '0.04em',
            '& .MuiButton-startIcon': { mr: 0.75, ml: 0 },
          }}
        >
          <Box component="span" lang={language}>
            {language.toUpperCase()}
          </Box>
        </Button>
      </Tooltip>
      <Menu
        id={menuId}
        anchorEl={anchor}
        open={anchor !== null}
        onClose={() => setAnchor(null)}
        anchorOrigin={{ vertical: 'bottom', horizontal: 'right' }}
        transformOrigin={{ vertical: 'top', horizontal: 'right' }}
        slotProps={{ list: { 'aria-label': t('common.language.menu') }, paper: { sx: { mt: 0.5, minWidth: 180 } } }}
      >
        {LANGUAGES.map((option) => {
          const selected = option === language;
          return (
            <MenuItem
              key={option}
              role="menuitemradio"
              aria-checked={selected}
              selected={selected}
              lang={option}
              onClick={() => choose(option)}
            >
              <ListItemIcon>
                <Flag language={option} />
              </ListItemIcon>
              <ListItemText>{t(`common.language.names.${option}`)}</ListItemText>
              {selected ? <CheckIcon fontSize="small" sx={{ ml: 2 }} /> : null}
            </MenuItem>
          );
        })}
      </Menu>
    </>
  );
}
