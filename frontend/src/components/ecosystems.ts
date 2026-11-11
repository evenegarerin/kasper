import { i18n } from '../i18n';

export interface EcosystemMark {
  label: string;
  monogram: string;
  hue: string;
  hueDark: string;
}

const MARKS: Record<string, EcosystemMark> = {
  npm: { label: 'npm', monogram: 'n', hue: '#B3262B', hueDark: '#F28B8F' },
  maven: { label: 'Maven', monogram: 'M', hue: '#8A3B12', hueDark: '#F0A27A' },
  gradle: { label: 'Gradle', monogram: 'Gr', hue: '#1F5E57', hueDark: '#86D1C6' },
  pypi: { label: 'PyPI', monogram: 'Py', hue: '#2B5C8A', hueDark: '#8FB8E6' },
  go: { label: 'Go', monogram: 'Go', hue: '#00708A', hueDark: '#6CCFE3' },
  crates: { label: 'crates.io', monogram: 'Rs', hue: '#8C4A12', hueDark: '#E8A971' },
  nuget: { label: 'NuGet', monogram: 'N', hue: '#5B3A8C', hueDark: '#C1A4EE' },
  rubygems: { label: 'RubyGems', monogram: 'Rb', hue: '#9B1B30', hueDark: '#F08A9D' },
  composer: { label: 'Composer', monogram: 'C', hue: '#4F5B93', hueDark: '#A9B3E8' },
  swift: { label: 'SwiftPM', monogram: 'Sw', hue: '#A8400E', hueDark: '#F5A27C' },
  pub: { label: 'pub.dev', monogram: 'Da', hue: '#0B6394', hueDark: '#7CC4EE' },
  docker: { label: 'Docker', monogram: 'D', hue: '#1D5FA8', hueDark: '#86B3F0' },
  github: { label: 'GitHub Actions', monogram: 'GH', hue: '#24292F', hueDark: '#C9D1D9' },
  nodejs: { label: 'Node.js', monogram: 'JS', hue: '#3C7A2E', hueDark: '#95D486' },
  java: { label: 'Java', monogram: 'J', hue: '#9A4A0D', hueDark: '#F0AA6E' },
  python: { label: 'Python', monogram: 'Py', hue: '#2F5E8F', hueDark: '#93BAE8' },
  dotnet: { label: '.NET', monogram: '.N', hue: '#512BD4', hueDark: '#B7A3F5' },
  runtime: { label: 'Runtime', monogram: 'R', hue: '#3D4A5E', hueDark: '#B4BDCB' },
};

const ALIASES: Record<string, string> = {
  'crates.io': 'crates',
  cargo: 'crates',
  golang: 'go',
  pip: 'pypi',
  gem: 'rubygems',
  bundler: 'rubygems',
  packagist: 'composer',
  swifturl: 'swift',
  swiftpm: 'swift',
  dart: 'pub',
  flutter: 'pub',
  '.net': 'dotnet',
  dotnetfx: 'dotnet',
  oci: 'docker',
  'container-image': 'docker',
  'github-actions': 'github',
  'github-action': 'github',
  'github actions': 'github',
  node: 'nodejs',
  'node.js': 'nodejs',
  jdk: 'java',
};

const NEUTRAL_HUE = '#4B5567';
const NEUTRAL_HUE_DARK = '#B4BDCB';

export function ecosystemMark(ecosystem: string): EcosystemMark {
  const key = ecosystem.trim().toLowerCase();
  const mark = MARKS[ALIASES[key] ?? key];
  if (mark) return mark;
  const label = ecosystem.trim() || i18n.t('common.unknown');
  return { label, monogram: label.charAt(0).toUpperCase(), hue: NEUTRAL_HUE, hueDark: NEUTRAL_HUE_DARK };
}
