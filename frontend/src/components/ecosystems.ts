import { i18n } from '../i18n';

/**
 * Ecosystem marks for EcosystemBadge: a monogram on a muted hue, never a brand logo.
 * Every hue carries white monogram text at 5.2:1 or better.
 */
export interface EcosystemMark {
  label: string;
  monogram: string;
  hue: string;
}

const MARKS: Record<string, EcosystemMark> = {
  npm: { label: 'npm', monogram: 'n', hue: '#B3262B' },
  maven: { label: 'Maven', monogram: 'M', hue: '#8A3B12' },
  pypi: { label: 'PyPI', monogram: 'Py', hue: '#2B5C8A' },
  go: { label: 'Go', monogram: 'Go', hue: '#00708A' },
  crates: { label: 'crates.io', monogram: 'Rs', hue: '#8C4A12' },
  nuget: { label: 'NuGet', monogram: 'N', hue: '#5B3A8C' },
  rubygems: { label: 'RubyGems', monogram: 'Rb', hue: '#9B1B30' },
  composer: { label: 'Composer', monogram: 'C', hue: '#4F5B93' },
  docker: { label: 'Docker', monogram: 'D', hue: '#1D5FA8' },
  github: { label: 'GitHub Actions', monogram: 'GH', hue: '#24292F' },
  nodejs: { label: 'Node.js', monogram: 'JS', hue: '#3C7A2E' },
  java: { label: 'Java', monogram: 'J', hue: '#9A4A0D' },
  python: { label: 'Python', monogram: 'Py', hue: '#2F5E8F' },
  runtime: { label: 'Runtime', monogram: 'R', hue: '#3D4A5E' },
};

const ALIASES: Record<string, string> = {
  'crates.io': 'crates',
  cargo: 'crates',
  golang: 'go',
  pip: 'pypi',
  gem: 'rubygems',
  oci: 'docker',
  'container-image': 'docker',
  'github-actions': 'github',
  'github-action': 'github',
  node: 'nodejs',
  'node.js': 'nodejs',
  jdk: 'java',
};

const NEUTRAL_HUE = '#4B5567';

export function ecosystemMark(ecosystem: string): EcosystemMark {
  const key = ecosystem.trim().toLowerCase();
  const mark = MARKS[ALIASES[key] ?? key];
  if (mark) return mark;
  const label = ecosystem.trim() || i18n.t('common.unknown');
  return { label, monogram: label.charAt(0).toUpperCase(), hue: NEUTRAL_HUE };
}
