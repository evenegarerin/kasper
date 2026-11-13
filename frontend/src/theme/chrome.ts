export const CHROME_HEADER_HEIGHT = 68;

export const WORDMARK_SIZE = 22;

export const chromeHeaderSx = {
  position: 'sticky',
  top: 0,
  zIndex: 'appBar',
  height: CHROME_HEADER_HEIGHT,
  bgcolor: 'background.default',
  borderBottom: 1,
  borderColor: 'divider',
} as const;

export const navLinkSx = {
  color: 'text.secondary',
  textDecoration: 'none',
  '&:hover': { textDecoration: 'underline' },
  '&[aria-current]': {
    color: 'text.primary',
    textDecoration: 'underline',
    textDecorationColor: 'currentColor',
    textDecorationThickness: '2px',
  },
} as const;
