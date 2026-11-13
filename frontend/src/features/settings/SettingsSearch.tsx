import { useState } from 'react';
import Autocomplete from '@mui/material/Autocomplete';
import Box from '@mui/material/Box';
import InputAdornment from '@mui/material/InputAdornment';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import SearchIcon from '@mui/icons-material/Search';
import { useTranslation } from 'react-i18next';
import { resolveSettings, searchSettings, type ResolvedSetting, type SettingsEntry } from './settingsIndex';

export function SettingsSearch({ onSelect }: { onSelect: (entry: SettingsEntry) => void }) {
  const { t } = useTranslation();
  const [inputValue, setInputValue] = useState('');
  const options = resolveSettings(t);

  return (
    <Autocomplete<ResolvedSetting, false, false, false>
      options={options}
      value={null}
      inputValue={inputValue}
      onInputChange={(_event, value, reason) => {
        if (reason !== 'reset') setInputValue(value);
      }}
      onChange={(_event, option) => {
        if (!option) return;
        setInputValue('');
        onSelect(option.entry);
      }}
      filterOptions={(all, state) => searchSettings(all, state.inputValue)}
      getOptionLabel={(option) => option.title}
      isOptionEqualToValue={(a, b) => a.entry.id === b.entry.id}
      groupBy={(option) => option.sectionTitle}
      noOptionsText={t('settings.search.noResults')}
      autoHighlight
      forcePopupIcon={false}
      sx={{ width: '100%', maxWidth: { lg: 560 } }}
      renderOption={(props, option) => {
        const { key, ...rest } = props;
        return (
          <Box component="li" key={key} {...rest}>
            <Box sx={{ minWidth: 0 }}>
              <Typography variant="body2" sx={{ fontWeight: 650 }}>
                {option.title}
              </Typography>
              <Typography
                variant="caption"
                color="text.secondary"
                component="p"
                sx={{ display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical', overflow: 'hidden' }}
              >
                {option.description}
              </Typography>
            </Box>
          </Box>
        );
      }}
      renderInput={(params) => (
        <TextField
          {...params}
          size="small"
          placeholder={t('settings.search.placeholder')}
          slotProps={{
            ...params.slotProps,
            input: {
              ...params.slotProps.input,
              startAdornment: (
                <InputAdornment position="start">
                  <SearchIcon fontSize="small" aria-hidden />
                </InputAdornment>
              ),
            },
            htmlInput: { ...params.slotProps.htmlInput, 'aria-label': t('settings.search.label') },
          }}
        />
      )}
    />
  );
}
