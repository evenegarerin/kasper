import type {
  Advisory,
  ApiToken,
  Component,
  ComponentGraph,
  EolInfo,
  MailLanguage,
  NotificationSettings,
  RepoDetail,
} from '../api/types';

export interface MockUser {
  id: number;
  email: string;
  password: string;
  emails: Array<{ email: string; verified: boolean }>;
  createdAt: string;
  mailLanguage?: MailLanguage;
}

export interface MockToken extends ApiToken {
  ownerId: number;
  secret: string;
}

export interface MockState {
  users: MockUser[];
  sessionUserId: number | null;
  tokens: MockToken[];
  repos: RepoDetail[];
  graphs: Record<string, ComponentGraph>;
  notificationSettings: NotificationSettings;
  verifyTokens: Record<string, string>;
  resetTokens: Record<string, string>;
  failedLogins: number;
  nextId: number;
}

export const DEMO_EMAIL = 'demo@kasper.dev';
export const DEMO_PASSWORD = 'correct horse battery';
export const UNVERIFIED_EMAIL = 'unverified@kasper.dev';
export const DEMO_UNSUBSCRIBE_TOKEN = 'demo-unsubscribe-token';

const days = (n: number) => new Date(Date.UTC(2026, 10, 5, 9, 30) - n * 86_400_000).toISOString();
const hours = (n: number) => new Date(Date.UTC(2026, 10, 5, 9, 30) - n * 3_600_000).toISOString();

type NodeSpec = [type: string, ecosystem: string, fullName: string, version: string | null, direct?: boolean];

const DEFAULT_LOCATIONS: Record<string, string> = {
  Maven: 'pom.xml',
  npm: 'package-lock.json',
  PyPI: 'requirements.txt',
  docker: 'Dockerfile',
  'GitHub Actions': '.github/workflows/ci.yml',
};

function splitName(ecosystem: string, fullName: string): { group: string | null; name: string } {
  const separator = ecosystem === 'Maven' ? ':' : ecosystem === 'npm' || ecosystem === 'GitHub Actions' ? '/' : null;
  const at = separator === null ? -1 : fullName.lastIndexOf(separator);
  if (at <= 0) return { group: null, name: fullName };
  return { group: fullName.slice(0, at), name: fullName.slice(at + 1) };
}

const PURL_TYPES: Record<string, string> = { Maven: 'maven', npm: 'npm', PyPI: 'pypi', docker: 'docker', 'GitHub Actions': 'githubactions' };

function purlFor(ecosystem: string, group: string | null, name: string, version: string | null): string | null {
  const type = PURL_TYPES[ecosystem];
  if (!type) return null;
  const namespace = group ? `${group.replace('@', '%40')}/` : '';
  return `pkg:${type}/${namespace}${name}${version === null ? '' : `@${version}`}`;
}

class GraphBuilder {
  private components: Component[] = [];
  private dependencies = new Map<number, Set<number>>();
  private ids = new Map<string, number>();
  private nextId: number;
  constructor(nextId: number) {
    this.nextId = nextId;
  }

  node(
    [type, ecosystem, fullName, version, direct = false]: NodeSpec,
    extra: { advisories?: Advisory[]; eol?: EolInfo | null; key?: string; location?: string | null } = {},
  ): number {
    const id = this.nextId++;
    this.ids.set(extra.key ?? fullName, id);
    const { group, name } = splitName(ecosystem, fullName);
    this.components.push({
      id,
      type,
      group,
      name,
      fullName,
      version,
      purl: purlFor(ecosystem, group, name, version),
      ecosystem,
      direct,
      location: extra.location !== undefined ? extra.location : (DEFAULT_LOCATIONS[ecosystem] ?? null),
      advisories: extra.advisories ?? [],
      eol: extra.eol ?? null,
    });
    return id;
  }

  edge(parent: string, ...children: string[]) {
    for (const child of children) {
      const p = this.ids.get(parent);
      const c = this.ids.get(child);
      if (p === undefined || c === undefined) throw new Error(`Unknown mock node in edge ${parent} -> ${child}`);
      const set = this.dependencies.get(p) ?? new Set<number>();
      set.add(c);
      this.dependencies.set(p, set);
    }
  }

  build(): { graph: ComponentGraph; nextId: number } {
    const dependencies = [...this.dependencies.entries()]
      .sort(([a], [b]) => a - b)
      .map(([ref, children]) => ({ ref, dependsOn: [...children].sort((a, b) => a - b) }));
    return { graph: { components: this.components, dependencies }, nextId: this.nextId };
  }
}

const adv = (id: string, severity: Advisory['severity'], summary: string, source = 'GHSA'): Advisory => ({
  id,
  source,
  severity,
  summary,
  url: source === 'GHSA' ? `https://github.com/advisories/${id}` : `https://nvd.nist.gov/vuln/detail/${id}`,
});

const eol = (product: string, cycle: string, eolDate: string | null, isEol: boolean): EolInfo => ({ product, cycle, eolDate, isEol });

interface Variant {
  legacy?: boolean;
  feature?: boolean;
}

function checkoutGraph(startId: number, v: Variant) {
  const g = new GraphBuilder(startId);
  g.node(['platform', 'runtime', 'java', v.legacy ? '11' : '17', true], {
    key: 'runtime:java',
    location: '.java-version',
    eol: v.legacy ? eol('java', '11', '2024-10-31', true) : eol('java', '17', '2027-10-31', false),
  });
  g.node(['container', 'docker', 'eclipse-temurin', v.legacy ? '11-jre' : '17-jre', true]);
  g.node(['library', 'Maven', 'org.springframework.boot:spring-boot-starter-web', v.legacy ? '2.7.18' : '3.1.5', true], {
    eol: v.legacy
      ? eol('spring-boot', '2.7', '2023-11-24', true)
      : eol('spring-boot', '3.1', '2024-06-30', true),
  });
  g.node(['library', 'Maven', 'org.springframework:spring-webmvc', v.legacy ? '5.3.31' : '6.0.13']);
  g.node(['library', 'Maven', 'org.springframework:spring-core', v.legacy ? '5.3.31' : '6.0.13']);
  g.node(['library', 'Maven', 'org.apache.tomcat.embed:tomcat-embed-core', v.legacy ? '9.0.83' : '10.1.15'], {
    advisories: [
      adv('GHSA-q3mw-pvr8-9ggc', 'HIGH', 'Apache Tomcat: denial of service via incomplete cleanup of HTTP/2 streams'),
    ],
  });
  g.node(['library', 'Maven', 'com.fasterxml.jackson.core:jackson-databind', '2.15.2']);
  g.node(['library', 'Maven', 'com.fasterxml.jackson.core:jackson-core', '2.15.2'], {
    advisories: [adv('GHSA-h46c-h94j-95f3', 'MODERATE', 'jackson-core can throw a StackoverflowError when processing deeply nested input')],
  });
  g.node(['library', 'Maven', 'org.yaml:snakeyaml', '1.33'], {
    advisories: [adv('GHSA-mjmj-j48q-9wg2', 'HIGH', 'SnakeYAML Constructor deserialization allows remote code execution')],
  });
  g.node(['library', 'Maven', 'org.postgresql:postgresql', '42.6.0', true]);
  g.node(['library', 'Maven', 'org.apache.logging.log4j:log4j-core', v.legacy ? '2.14.1' : '2.21.1', true], {
    advisories: v.legacy
      ? [adv('CVE-2021-44228', 'CRITICAL', 'Log4Shell: JNDI lookup in log messages allows remote code execution', 'NVD')]
      : [],
  });
  g.node(['library', 'Maven', 'org.apache.logging.log4j:log4j-api', v.legacy ? '2.14.1' : '2.21.1']);
  if (v.feature) {
    g.node(['library', 'Maven', 'io.github.resilience4j:resilience4j-retry', '2.1.0', true]);
    g.node(['library', 'Maven', 'io.github.resilience4j:resilience4j-core', '2.1.0']);
  }

  g.edge('eclipse-temurin', 'runtime:java');
  g.edge('org.springframework.boot:spring-boot-starter-web', 'org.springframework:spring-webmvc', 'org.apache.tomcat.embed:tomcat-embed-core', 'com.fasterxml.jackson.core:jackson-databind', 'org.yaml:snakeyaml');
  g.edge('org.springframework:spring-webmvc', 'org.springframework:spring-core');
  g.edge('com.fasterxml.jackson.core:jackson-databind', 'com.fasterxml.jackson.core:jackson-core');
  g.edge('org.apache.logging.log4j:log4j-core', 'org.apache.logging.log4j:log4j-api');
  if (v.feature) g.edge('io.github.resilience4j:resilience4j-retry', 'io.github.resilience4j:resilience4j-core');
  return g.build();
}

function storefrontGraph(startId: number, v: Variant) {
  const g = new GraphBuilder(startId);
  g.node(['platform', 'runtime', 'nodejs', v.legacy ? '16.20.2' : '18.19.0', true], {
    key: 'runtime:node',
    location: '.nvmrc',
    eol: v.legacy ? eol('nodejs', '16', '2023-09-11', true) : eol('nodejs', '18', '2025-04-30', true),
  });
  g.node(['container', 'docker', 'node', v.legacy ? '16-alpine' : '18-alpine', true], { key: 'image:node' });
  g.node(['container', 'docker', 'nginx', '1.25.3-alpine', true]);
  g.node(['library', 'npm', 'next', '13.4.19', true], {
    advisories: [
      adv('GHSA-fr5h-rqp8-mj6g', 'HIGH', 'Next.js Server-Side Request Forgery in Server Actions'),
      adv('GHSA-gp8f-8m3g-qvj9', 'HIGH', 'Next.js cache poisoning'),
    ],
  });
  g.node(['library', 'npm', 'react', '18.2.0', true]);
  g.node(['library', 'npm', 'react-dom', '18.2.0', true]);
  g.node(['library', 'npm', 'scheduler', '0.23.0']);
  g.node(['library', 'npm', 'loose-envify', '1.4.0']);
  g.node(['library', 'npm', 'js-tokens', '4.0.0']);
  g.node(['library', 'npm', 'postcss', '8.4.14'], {
    advisories: [adv('GHSA-7fh5-64p2-3v2j', 'MODERATE', 'PostCSS line return parsing error')],
  });
  g.node(['library', 'npm', 'nanoid', '3.3.6']);
  g.node(['library', 'npm', 'axios', '1.5.0', true], {
    advisories: [adv('GHSA-wf5p-g6vw-rhxx', 'MODERATE', 'Axios Cross-Site Request Forgery vulnerability')],
  });
  g.node(['library', 'npm', 'follow-redirects', '1.15.2'], {
    advisories: [
      adv('GHSA-jchw-25xp-jwwc', 'MODERATE', 'Improper input validation in follow-redirects'),
      adv('GHSA-cxjh-pqwp-8mfp', 'MODERATE', 'follow-redirects Proxy-Authorization header kept across hosts'),
    ],
  });
  g.node(['library', 'npm', 'lodash', '4.17.20', true], {
    advisories: [adv('GHSA-35jh-r3h4-6jhm', 'HIGH', 'Command injection in lodash template')],
  });
  g.node(['library', 'npm', 'semver', '7.5.1'], {
    advisories: [adv('GHSA-c2qf-rxjj-qqgw', 'MODERATE', 'semver vulnerable to Regular Expression Denial of Service')],
  });
  g.node(['library', 'npm', 'eslint-plugin-import', '2.28.1', true]);
  g.node(['library', 'npm', 'eslint-module-utils', '2.8.0']);
  g.node(['library', 'npm', 'debug', '3.2.7']);
  g.node(['library', 'npm', 'ms', '2.1.3']);
  if (v.feature) {
    g.node(['library', 'npm', 'zod', '3.22.4', true]);
  }

  g.edge('image:node', 'runtime:node');
  g.edge('next', 'react', 'react-dom', 'postcss', 'semver');
  g.edge('react', 'loose-envify');
  g.edge('react-dom', 'react', 'scheduler', 'loose-envify');
  g.edge('scheduler', 'loose-envify');
  g.edge('loose-envify', 'js-tokens');
  g.edge('postcss', 'nanoid');
  g.edge('axios', 'follow-redirects');
  g.edge('eslint-plugin-import', 'eslint-module-utils', 'debug', 'semver');
  g.edge('eslint-module-utils', 'debug');
  g.edge('debug', 'ms', 'eslint-module-utils');
  g.edge('ms', 'debug');
  return g.build();
}

function docsGraph(startId: number) {
  const g = new GraphBuilder(startId);
  g.node(['platform', 'runtime', 'python', '3.12.7', true], { key: 'runtime:python', location: '.python-version', eol: eol('python', '3.12', '2028-10-31', false) });
  g.node(['container', 'docker', 'python', '3.12-slim', true], { key: 'image:python' });
  g.edge('image:python', 'runtime:python');
  g.node(['library', 'PyPI', 'mkdocs', '1.6.1', true]);
  g.node(['library', 'PyPI', 'mkdocs-material', '9.5.44', true]);
  g.node(['library', 'PyPI', 'jinja2', '3.1.4']);
  g.node(['library', 'PyPI', 'markupsafe', '3.0.2']);
  g.node(['library', 'PyPI', 'pyyaml', '6.0.2']);
  g.node(['library', 'GitHub Actions', 'actions/checkout', null, true]);
  g.edge('mkdocs', 'jinja2', 'pyyaml');
  g.edge('mkdocs-material', 'mkdocs', 'jinja2');
  g.edge('jinja2', 'markupsafe');
  return g.build();
}

function countFindings(graph: ComponentGraph) {
  return {
    vulnerable: graph.components.filter((n) => n.advisories.length > 0).length,
    eol: graph.components.filter((n) => n.eol?.isEol).length,
  };
}

export function createSeedState(): MockState {
  let nextId = 1000;
  const graphs: Record<string, ComponentGraph> = {};
  const branch = (id: number, name: string, lastCommit: string, lastScanAt: string, built: { graph: ComponentGraph; nextId: number }) => {
    graphs[String(id)] = built.graph;
    nextId = built.nextId;
    return { id, name, lastCommit, lastScanAt, findings: countFindings(built.graph) };
  };

  const repos: RepoDetail[] = [
    {
      id: 1,
      remoteUrl: 'git@github.com:acme/checkout-service.git',
      displayName: 'acme/checkout-service',
      defaultBranch: 'main',
      branches: [
        branch(11, 'release/2.4', '3f9c1e2', days(41), checkoutGraph(nextId, { legacy: true })),
        branch(12, 'main', 'a71d0b4', hours(3), checkoutGraph(nextId, {})),
        branch(13, 'feature/payment-retry', 'c02e9aa', days(1), checkoutGraph(nextId, { feature: true })),
      ],
    },
    {
      id: 2,
      remoteUrl: 'https://github.com/acme/storefront-web.git',
      displayName: 'acme/storefront-web',
      defaultBranch: 'develop',
      branches: [
        branch(21, 'develop', '9be4410', hours(20), storefrontGraph(nextId, {})),
        branch(22, 'main', '51a2c7f', days(9), storefrontGraph(nextId, {})),
        branch(23, 'legacy/v1', '0dd31b8', days(212), storefrontGraph(nextId, { legacy: true })),
        branch(24, 'feat/zod-forms', 'e6f7a10', days(2), storefrontGraph(nextId, { feature: true })),
      ],
    },
    {
      id: 3,
      remoteUrl: 'git@gitlab.com:progeek/kasper-docs.git',
      displayName: 'progeek/kasper-docs',
      defaultBranch: 'main',
      branches: [branch(31, 'main', '7aa0f3d', days(6), docsGraph(nextId))],
    },
  ];

  return {
    users: [
      {
        id: 1,
        email: DEMO_EMAIL,
        password: DEMO_PASSWORD,
        emails: [
          { email: DEMO_EMAIL, verified: true },
          { email: 'ci-bot@acme.example', verified: true },
          { email: 'jo.personal@example.org', verified: false },
        ],
        createdAt: days(180),
        mailLanguage: 'en',
      },
      {
        id: 2,
        email: UNVERIFIED_EMAIL,
        password: DEMO_PASSWORD,
        emails: [{ email: UNVERIFIED_EMAIL, verified: false }],
        createdAt: days(1),
        mailLanguage: 'en',
      },
    ],
    sessionUserId: null,
    tokens: [
      { id: 1, ownerId: 1, name: 'Work laptop', createdAt: days(120), lastUsedAt: hours(3), secret: 'ksp_mock_worklaptop' },
      { id: 2, ownerId: 1, name: 'Build server', createdAt: days(60), lastUsedAt: days(9), secret: 'ksp_mock_buildserver' },
      { id: 3, ownerId: 1, name: 'Old desktop', createdAt: days(170), lastUsedAt: null, secret: 'ksp_mock_olddesktop' },
    ],
    repos,
    graphs,
    notificationSettings: {
      defaultMode: 'ON',
      repos: [{ repositoryId: 3, mode: 'OFF' }],
    },
    verifyTokens: { 'demo-verify-token': UNVERIFIED_EMAIL },
    resetTokens: { 'demo-reset-token': DEMO_EMAIL },
    failedLogins: 0,
    nextId,
  };
}

export type { ApiToken };
