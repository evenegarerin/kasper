import { useId, type ReactNode } from 'react';
import Box from '@mui/material/Box';
import Drawer from '@mui/material/Drawer';
import IconButton from '@mui/material/IconButton';
import Link from '@mui/material/Link';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import ChevronRightIcon from '@mui/icons-material/ChevronRight';
import CloseIcon from '@mui/icons-material/Close';
import OpenInNewIcon from '@mui/icons-material/OpenInNew';
import type { Advisory, ComponentGraph, Component } from '../../api/types';
import { visuallyHidden } from '../../components/a11y';
import { BreakableText } from '../../components/BreakableText';
import { CopyButton } from '../../components/CopyButton';
import { EcosystemBadge } from '../../components/EcosystemBadge';
import { formatDate } from '../../components/format';
import { safeHref } from '../../components/safeUrl';
import { IconTile } from '../../components/IconTile';
import { KindIcon } from '../../components/KindIcon';
import { compareSeverity, severityTone } from '../../components/severity';
import { EolBadge, OkBadge, SeverityBadge } from '../../components/SeverityBadge';
import { ToneBadge, ToneIcon } from '../../components/ToneBadge';
import { fonts } from '../../theme/theme';
import { enter } from './motion';
import { highestSeverity, isEol, isVulnerable, kindLabel } from './technology';
import { useTranslation } from 'react-i18next';

interface NodeDetailsDrawerProps {
  graph: ComponentGraph | undefined;
  nodeId: number | null;
  onClose: () => void;
  onSelect: (nodeId: number) => void;
}

function Field({ label, children }: { label: string; children: ReactNode }) {
  return (
    <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '104px minmax(0, 1fr)', sm: '120px minmax(0, 1fr)' }, gap: 1.5, py: 0.75, alignItems: 'baseline' }}>
      <Typography component="dt" variant="body2" color="text.secondary">
        {label}
      </Typography>
      <Typography component="dd" variant="body2" sx={{ m: 0, minWidth: 0, wordBreak: 'break-word', fontWeight: 550 }}>
        {children}
      </Typography>
    </Box>
  );
}

function SectionTitle({ id, children, count }: { id: string; children: string; count?: number }) {
  return (
    <Stack direction="row" spacing={1} sx={{ alignItems: 'center', mb: 1.5 }}>
      <Typography id={id} variant="h6" component="h3">
        {children}
      </Typography>
      {count !== undefined && count > 0 ? (
        <Box
          component="span"
          aria-hidden
          sx={{ fontSize: 12, fontWeight: 700, minWidth: 22, height: 22, px: 0.75, display: 'inline-grid', placeItems: 'center', borderRadius: 11, bgcolor: 'background.subtle', border: 1, borderColor: 'divider', color: 'text.secondary' }}
        >
          {count}
        </Box>
      ) : null}
    </Stack>
  );
}

function AdvisoryCard({ advisory, index }: { advisory: Advisory; index: number }) {
  const { t } = useTranslation();
  const advisoryHref = safeHref(advisory.url);
  const tone = severityTone(advisory.severity);
  return (
    <Box
      component="li"
      sx={{
        position: 'relative',
        border: 1,
        borderColor: 'divider',
        borderRadius: 2.5,
        bgcolor: 'background.paper',
        boxShadow: 1,
        p: 2,
        pl: 2.5,
        overflow: 'hidden',
        '&::before': { content: '""', position: 'absolute', left: 0, top: 0, bottom: 0, width: 4, bgcolor: `tone.${tone}.solid` },
        ...enter(index),
      }}
    >
      <Stack direction="row" spacing={1} useFlexGap sx={{ alignItems: 'center', flexWrap: 'wrap', mb: 1 }}>
        <SeverityBadge severity={advisory.severity} />
        {advisoryHref ? (
          <Link
            href={advisoryHref}
            target="_blank"
            rel="noopener noreferrer"
            sx={{ fontFamily: fonts.mono, fontSize: 13, fontWeight: 600, display: 'inline-flex', alignItems: 'center', gap: 0.5, wordBreak: 'break-all' }}
          >
            {advisory.id}
            <OpenInNewIcon sx={{ fontSize: 14 }} aria-label={t('repos.drawer.opensInNewTab')} />
          </Link>
        ) : (
          <Typography component="span" sx={{ fontFamily: fonts.mono, fontSize: 13, fontWeight: 600, wordBreak: 'break-all' }}>
            {advisory.id}
          </Typography>
        )}
        <Typography component="span" variant="caption" color="text.secondary" sx={{ ml: 'auto' }}>
          {advisory.source}
        </Typography>
      </Stack>
      <Typography variant="body2">{advisory.summary}</Typography>
    </Box>
  );
}

function RelatedList({ title, nodes, onSelect }: { title: string; nodes: Component[]; onSelect: (id: number) => void }) {
  const { t } = useTranslation();
  if (nodes.length === 0) return null;
  return (
    <Box>
      <Typography variant="subtitle2" component="h3" sx={{ mb: 1 }}>
        {title}{' '}
        <Box component="span" sx={{ color: 'text.secondary', fontWeight: 500 }}>
          ({nodes.length})
        </Box>
      </Typography>
      <Box component="ul" sx={{ listStyle: 'none', p: 0, m: 0, border: 1, borderColor: 'divider', borderRadius: 2.5, overflow: 'hidden' }}>
        {nodes.map((n) => {
          const vulnerable = isVulnerable(n);
          const eol = isEol(n);
          return (
            <Box component="li" key={n.id} sx={{ '& + &': { borderTop: 1, borderColor: 'divider' } }}>
              <Box
                component="button"
                type="button"
                onClick={() => onSelect(n.id)}
                sx={{
                  all: 'unset',
                  position: 'relative',
                  boxSizing: 'border-box',
                  width: '100%',
                  display: 'flex',
                  alignItems: 'center',
                  gap: 1,
                  px: 1.5,
                  py: 1,
                  cursor: 'pointer',
                  transition: 'background-color 120ms ease-out',
                  '&:hover': { bgcolor: 'action.hover' },
                  '&:hover .related-chevron': { transform: 'translateX(2px)' },
                  '&:focus-visible': { outline: '2px solid', outlineColor: 'primary.main', outlineOffset: -2 },
                }}
              >
                <Box sx={{ display: 'inline-flex', color: 'text.secondary', '& svg': { fontSize: 16 } }}>
                  {vulnerable ? (
                    <ToneIcon tone={severityTone(highestSeverity(n.advisories))} sx={{ color: `tone.${severityTone(highestSeverity(n.advisories))}.fg` }} />
                  ) : eol ? (
                    <ToneIcon tone="eol" sx={{ color: 'tone.eol.fg' }} />
                  ) : (
                    <ToneIcon tone="ok" />
                  )}
                </Box>
                <Typography component="span" variant="body2" sx={{ fontWeight: 600, minWidth: 0, flex: '0 1 auto', overflowWrap: 'break-word' }}>
                  <BreakableText text={n.fullName} />
                </Typography>
                <Typography component="span" sx={{ fontFamily: fonts.mono, fontSize: 12.5, color: 'text.secondary', flexShrink: 0 }}>
                  {n.version}
                </Typography>
                {vulnerable || eol ? (
                  <Box component="span" sx={visuallyHidden}>
                    {[vulnerable ? t('repos.drawer.hasAdvisories') : null, eol ? t('repos.drawer.isEol') : null].filter(Boolean).join(', ')}
                  </Box>
                ) : null}
                <ChevronRightIcon className="related-chevron" aria-hidden sx={{ ml: 'auto', fontSize: 18, color: 'text.secondary', transition: 'transform 120ms ease-out' }} />
              </Box>
            </Box>
          );
        })}
      </Box>
    </Box>
  );
}

function Details({
  node,
  graph,
  onClose,
  onSelect,
  titleId,
}: {
  node: Component;
  graph: ComponentGraph;
  onClose: () => void;
  onSelect: (id: number) => void;
  titleId: string;
}) {
  const { t } = useTranslation();
  const byId = new Map(graph.components.map((n) => [n.id, n]));
  const parents = graph.dependencies
    .filter((d) => d.ref !== node.id && d.dependsOn.includes(node.id))
    .map((d) => byId.get(d.ref))
    .filter((n): n is Component => n !== undefined);
  const children = (graph.dependencies.find((d) => d.ref === node.id)?.dependsOn ?? [])
    .filter((id) => id !== node.id)
    .map((id) => byId.get(id))
    .filter((n): n is Component => n !== undefined);
  const advisories = [...node.advisories].sort((a, b) => compareSeverity(a.severity, b.severity));
  const highestTone = severityTone(highestSeverity(advisories));
  const eol = node.eol;

  return (
    <Box>
      <Box
        sx={{
          position: 'sticky',
          top: 0,
          zIndex: 1,
          px: 3,
          pt: 2.5,
          pb: 2.5,
          bgcolor: 'background.subtle',
          borderBottom: 1,
          borderColor: 'divider',
        }}
      >
        <Stack direction="row" spacing={1.5} sx={{ alignItems: 'flex-start' }}>
          <IconTile size={40} iconSize={22} decorative={false}>
            <KindIcon kind={node.type} labelled />
          </IconTile>
          <Box sx={{ flexGrow: 1, minWidth: 0 }}>
            <Stack direction="row" useFlexGap sx={{ gap: 1, alignItems: 'center', flexWrap: 'wrap', mb: 0.5 }}>
              <Typography variant="body2" component="span" color="text.secondary" sx={{ fontWeight: 600 }}>
                {kindLabel(node.type)}
              </Typography>
              <Box component="span" aria-hidden sx={{ color: 'text.secondary' }}>
                ·
              </Box>
              <EcosystemBadge ecosystem={node.ecosystem} />
            </Stack>
            <Typography id={titleId} variant="h5" component="h2" sx={{ overflowWrap: 'break-word', lineHeight: 1.25 }}>
              <BreakableText text={node.fullName} />
            </Typography>
            <Typography sx={{ fontFamily: fonts.mono, fontSize: 14, color: 'text.secondary', mt: 0.25, wordBreak: 'break-all' }}>
              {node.version}
            </Typography>
          </Box>
          <IconButton aria-label={t('repos.drawer.close')} onClick={onClose} sx={{ mt: -0.5, mr: -1 }}>
            <CloseIcon />
          </IconButton>
        </Stack>
        <Stack direction="row" useFlexGap sx={{ gap: 0.75, mt: 2, flexWrap: 'wrap' }}>
          {advisories.length > 0 ? (
            <ToneBadge
              tone={highestTone === 'unrated' ? 'critical' : highestTone}
              size="md"
              label={t('common.findings.advisory', { count: advisories.length })}
            />
          ) : null}
          {isEol(node) ? <EolBadge size="md" /> : null}
          {advisories.length === 0 && !isEol(node) ? <OkBadge size="md" /> : null}
          <ToneBadge tone="unrated" size="md" icon={false} emphasis="outline" label={node.direct ? t('repos.drawer.directDependency') : t('repos.drawer.transitiveDependency')} />
        </Stack>
      </Box>

      <Stack spacing={3.5} sx={{ p: 3 }}>
        {node.purl ? (
          <Box>
            <Typography variant="eyebrow" color="text.secondary" component="p" sx={{ mb: 0.75 }}>
              {t('repos.drawer.packageUrl')}
            </Typography>
            <Stack
              direction="row"
              sx={{ alignItems: 'center', gap: 0.5, bgcolor: 'background.subtle', border: 1, borderColor: 'divider', borderRadius: 2, pl: 1.5, pr: 0.5, py: 0.5 }}
            >
              <Box component="code" sx={{ fontFamily: fonts.mono, fontSize: 12.5, overflowWrap: 'anywhere', flexGrow: 1 }}>
                <BreakableText text={node.purl} />
              </Box>
              <CopyButton text={node.purl} label={t('repos.drawer.copyPackageUrl')} />
            </Stack>
          </Box>
        ) : null}

        {node.location ? (
          <Box>
            <Typography variant="eyebrow" color="text.secondary" component="p" sx={{ mb: 0.75 }}>
              {t('repos.drawer.location')}
            </Typography>
            <Box component="code" sx={{ fontFamily: fonts.mono, fontSize: 12.5, overflowWrap: 'anywhere' }}>
              <BreakableText text={node.location} />
            </Box>
          </Box>
        ) : null}

        <Box component="section" aria-labelledby={`${titleId}-adv`}>
          <SectionTitle id={`${titleId}-adv`} count={advisories.length}>
            {t('repos.drawer.advisories')}
          </SectionTitle>
          {advisories.length === 0 ? (
            <Stack direction="row" spacing={1} sx={{ alignItems: 'center', color: 'text.secondary' }}>
              <ToneIcon tone="ok" sx={{ fontSize: 18, color: 'tone.ok.fg' }} />
              <Typography variant="body2" color="text.secondary">
                {t('repos.drawer.noAdvisories')}
              </Typography>
            </Stack>
          ) : (
            <Stack component="ul" spacing={1.5} sx={{ listStyle: 'none', p: 0, m: 0 }}>
              {advisories.map((a, i) => (
                <AdvisoryCard key={a.id} advisory={a} index={i} />
              ))}
            </Stack>
          )}
        </Box>

        <Box component="section" aria-labelledby={`${titleId}-eol`}>
          <SectionTitle id={`${titleId}-eol`}>{t('repos.drawer.endOfLife')}</SectionTitle>
          {eol ? (
            <Box
              sx={{
                border: 1,
                borderRadius: 2.5,
                p: 2,
                borderColor: eol.isEol ? 'tone.eol.border' : 'divider',
                bgcolor: eol.isEol ? 'tone.eol.bg' : 'background.subtle',
              }}
            >
              {eol.isEol ? (
                <EolBadge
                  label={eol.eolDate ? t('repos.drawer.eolSince', { date: formatDate(eol.eolDate) }) : t('repos.drawer.endOfLife')}
                  emphasis="solid"
                />
              ) : (
                <OkBadge label={t('repos.drawer.supported')} />
              )}
              <Box component="dl" sx={{ m: 0, mt: 1.5 }}>
                <Field label={t('repos.drawer.product')}>{eol.product}</Field>
                <Field label={t('repos.drawer.cycle')}>
                  <Box component="span" sx={{ fontFamily: fonts.mono, fontSize: 13 }}>
                    {eol.cycle}
                  </Box>
                </Field>
                <Field label={eol.isEol ? t('repos.drawer.ended') : t('repos.drawer.supportedUntil')}>
                  {formatDate(eol.eolDate, t('repos.drawer.noDate'))}
                </Field>
              </Box>
            </Box>
          ) : (
            <Typography variant="body2" color="text.secondary">
              {t('repos.drawer.noLifecycle')}
            </Typography>
          )}
        </Box>

        {parents.length > 0 || children.length > 0 ? (
          <Stack spacing={2.5} sx={{ pt: 0.5 }}>
            <RelatedList title={t('repos.drawer.requiredBy')} nodes={parents} onSelect={onSelect} />
            <RelatedList title={t('repos.drawer.dependsOn')} nodes={children} onSelect={onSelect} />
          </Stack>
        ) : null}
      </Stack>
    </Box>
  );
}

export function NodeDetailsDrawer({ graph, nodeId, onClose, onSelect }: NodeDetailsDrawerProps) {
  const titleId = useId();
  const node = nodeId === null ? undefined : graph?.components.find((n) => n.id === nodeId);
  return (
    <Drawer
      anchor="right"
      open={node !== undefined}
      onClose={onClose}
      slotProps={{
        paper: { sx: { width: { xs: '100%', sm: 500 } }, role: 'dialog', 'aria-modal': true, 'aria-labelledby': titleId },
      }}
    >
      {node && graph ? <Details node={node} graph={graph} onClose={onClose} onSelect={onSelect} titleId={titleId} /> : null}
    </Drawer>
  );
}
