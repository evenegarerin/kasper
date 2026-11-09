'use strict'

const fs = require('fs')
const path = require('path')
const yarnClassic = require('@yarnpkg/lockfile')
const { parseSyml } = require('@yarnpkg/parsers')
const yaml = require('js-yaml')
const jsonc = require('jsonc-parser')
const minimatch = require('minimatch')

const PROTOCOL = /^[A-Za-z][A-Za-z0-9+.-]*:/
const PROJECT_PROTOCOLS = new Set(['workspace', 'link', 'portal', 'file', 'exec'])

const isExactVersion = (version) => typeof version === 'string' && version !== '' && !/[:/\s]/.test(version)
const nameLength = (specifier) => {
  const at = specifier.indexOf('@', 1)
  return at > 0 ? at : 0
}
const protocolOf = (reference) => (PROTOCOL.test(reference) ? reference.slice(0, reference.indexOf(':')) : '')
const directoryPrefix = (file) => (file.includes('/') ? file.slice(0, file.lastIndexOf('/') + 1) : '')
const keysOf = (map) => (map && typeof map === 'object' && !Array.isArray(map) ? Object.keys(map) : [])
const entriesOf = (map) => (map && typeof map === 'object' && !Array.isArray(map) ? Object.entries(map) : [])

class LockGraph {
  constructor () {
    this.packages = new Map()
    this.projects = new Set()
    this.dependencies = []
  }

  addPackage (id, name, version) {
    if (!this.packages.has(id)) this.packages.set(id, { name, version })
  }

  addProject (id) {
    this.projects.add(id)
  }

  addDependency (from, to) {
    if (to !== undefined && to !== null && to !== '' && from !== to) this.dependencies.push([from, to])
  }

  records (manifest, directIsKnown) {
    const key = ({ name, version }) => `${name}@${version}`
    const direct = new Set()
    const edges = new Set()
    for (const [from, to] of this.dependencies) {
      const target = this.packages.get(to)
      if (!target) continue
      if (this.projects.has(from)) direct.add(key(target))
      else if (this.packages.has(from)) edges.add(`${key(this.packages.get(from))}\t${key(target)}`)
    }
    const nodes = new Map()
    for (const node of this.packages.values()) {
      if (!nodes.has(key(node))) nodes.set(key(node), node)
    }
    const out = []
    for (const [id, node] of nodes) {
      const isDirect = directIsKnown ? String(direct.has(id)) : ''
      out.push(`node\tpackage\tnpm\t${node.name}\t${node.version}\t${isDirect}\t${manifest}`)
    }
    for (const edge of edges) {
      const [from, to] = edge.split('\t')
      if (from !== to) out.push(`edge\tnpm\t${from}\t${to}\t${manifest}`)
    }
    return out
  }
}

function readPackageJson (repo, file) {
  return JSON.parse(fs.readFileSync(path.join(repo, file), 'utf8'))
}

function normalizedPattern (pattern) {
  return pattern.replace(/^(\.\/)+/, '').replace(/\/+$/, '')
}

function isWorkspaceDirectory (patterns, directory) {
  let included = false
  for (const raw of patterns) {
    if (typeof raw !== 'string') continue
    const negated = raw.startsWith('!')
    const pattern = normalizedPattern(negated ? raw.slice(1) : raw)
    if (!minimatch(directory, pattern, { dot: true })) continue
    if (negated) return false
    included = true
  }
  return included
}

function classicProjectManifests (repo, manifest, packageJsonFiles) {
  const prefix = directoryPrefix(manifest)
  const rootFile = `${prefix}package.json`
  if (!packageJsonFiles.includes(rootFile)) return null
  const root = readPackageJson(repo, rootFile)
  const workspaces = Array.isArray(root.workspaces) ? root.workspaces : (root.workspaces && Array.isArray(root.workspaces.packages) ? root.workspaces.packages : [])
  const manifests = [[rootFile, root]]
  for (const file of packageJsonFiles) {
    if (file === rootFile || !file.startsWith(prefix)) continue
    const directory = file.slice(prefix.length, file.length - '/package.json'.length)
    if (isWorkspaceDirectory(workspaces, directory)) manifests.push([file, readPackageJson(repo, file)])
  }
  return manifests
}

function scanYarn (repo, manifest, packageJsonFiles) {
  const text = fs.readFileSync(path.join(repo, manifest), 'utf8')
  const isBerry = /^__metadata:/m.test(text)
  const descriptorEntry = new Map()
  const entries = []
  if (isBerry) {
    for (const [key, value] of Object.entries(parseSyml(text))) {
      if (key === '__metadata') continue
      const entry = { descriptors: key.split(',').map((part) => part.trim()).filter(Boolean), value }
      entries.push(entry)
      for (const descriptor of entry.descriptors) if (!descriptorEntry.has(descriptor)) descriptorEntry.set(descriptor, entry)
    }
  } else {
    const parsed = yarnClassic.parse(text)
    if (parsed.type !== 'success') throw new Error(`@yarnpkg/lockfile: ${parsed.type}`)
    const byValue = new Map()
    for (const [descriptor, value] of Object.entries(parsed.object)) {
      if (!byValue.has(value)) {
        const entry = { descriptors: [], value }
        byValue.set(value, entry)
        entries.push(entry)
      }
      byValue.get(value).descriptors.push(descriptor)
      if (!descriptorEntry.has(descriptor)) descriptorEntry.set(descriptor, byValue.get(value))
    }
  }
  const graph = new LockGraph()
  const resolutionEntry = new Map()
  for (const entry of entries) {
    const version = entry.value.version === undefined ? '' : String(entry.value.version)
    let name
    let reference
    if (isBerry) {
      const resolution = String(entry.value.resolution || '')
      const length = nameLength(resolution)
      if (!length) throw new Error(`entry ${entry.descriptors.join(', ')} has no resolution`)
      resolutionEntry.set(resolution, entry)
      name = resolution.slice(0, length)
      reference = resolution.slice(length + 1)
    } else {
      const first = entry.descriptors[0]
      name = first.slice(0, nameLength(first))
      reference = first.slice(nameLength(first) + 1)
      if (reference.startsWith('npm:')) {
        const alias = reference.slice(4)
        if (nameLength(alias)) name = alias.slice(0, nameLength(alias))
        reference = ''
      }
    }
    const protocol = protocolOf(reference)
    if (protocol === 'patch') entry.kind = 'patch'
    else if (PROJECT_PROTOCOLS.has(protocol)) {
      entry.kind = 'project'
      graph.addProject(entry)
    } else if (isExactVersion(version)) {
      entry.kind = 'package'
      graph.addPackage(entry, name, version)
    }
  }
  const target = (descriptor) => {
    const entry = descriptorEntry.get(descriptor)
    if (!entry || entry.kind !== 'patch') return entry
    let inner = String(entry.value.resolution)
    inner = inner.slice(inner.indexOf('@patch:') + 7)
    if (inner.includes('#')) inner = inner.slice(0, inner.indexOf('#'))
    return resolutionEntry.get(decodeURIComponent(inner))
  }
  const resolve = (name, range) => {
    let entry = target(`${name}@${range}`)
    if (!entry && isBerry && !PROTOCOL.test(range)) entry = target(`${name}@npm:${range}`)
    return entry
  }
  for (const entry of entries) {
    if (entry.kind === 'patch') continue
    for (const section of ['dependencies', 'optionalDependencies']) {
      for (const [name, range] of entriesOf(entry.value[section])) graph.addDependency(entry, resolve(name, String(range)))
    }
  }
  let directIsKnown = true
  if (!isBerry) {
    const manifests = classicProjectManifests(repo, manifest, packageJsonFiles)
    if (manifests === null) directIsKnown = false
    else {
      for (const [file, json] of manifests) {
        const project = `manifest:${file}`
        graph.addProject(project)
        for (const section of ['dependencies', 'devDependencies', 'optionalDependencies']) {
          for (const [name, range] of entriesOf(json[section])) {
            if (typeof range === 'string') graph.addDependency(project, resolve(name, range))
          }
        }
      }
    }
  }
  return graph.records(manifest, directIsKnown)
}

function scanPnpm (repo, manifest) {
  const documents = yaml.loadAll(fs.readFileSync(path.join(repo, manifest), 'utf8'), null, { schema: yaml.FAILSAFE_SCHEMA }).filter((document) => document !== null && document !== undefined)
  const lock = documents[documents.length - 1] || {}
  const version = lock.lockfileVersion === undefined ? '' : String(lock.lockfileVersion)
  if (version === '') throw new Error('no lockfileVersion')
  const major = parseFloat(version)
  if (!/^[0-9]+(\.[0-9]+)?$/.test(version) || major < 5 || major > 9) throw new Error(`unsupported lockfileVersion ${version}`)
  const packages = lock.packages || {}
  const snapshots = lock.snapshots || {}
  const keys = [...new Set([...keysOf(packages), ...keysOf(snapshots)])]
  const known = new Set(keys)
  const graph = new LockGraph()
  const withoutPeers = (key) => (key.includes('(') ? key.slice(0, key.indexOf('(')) : key)
  const field = (key, name) => {
    for (const candidate of [key, withoutPeers(key)]) {
      for (const section of [packages, snapshots]) {
        const record = section[candidate]
        if (record && typeof record === 'object' && record[name] !== undefined) return String(record[name])
      }
    }
    return ''
  }
  const isLocal = (key) => [key, withoutPeers(key)].some((candidate) => [packages, snapshots].some((section) => {
    const resolution = section[candidate] && section[candidate].resolution
    return resolution && typeof resolution === 'object' && resolution.directory !== undefined
  }))
  for (const key of keys) {
    let base = withoutPeers(key)
    let name = field(key, 'name')
    let packageVersion = field(key, 'version')
    if (isLocal(key) || /(^|@)(file|link):/.test(base)) {
      graph.addProject(key)
      continue
    }
    if (base.startsWith('/')) base = base.slice(1)
    else if (major < 6 && name === '') continue
    if (major < 6) {
      const segments = base.split('/')
      const nameSegments = base.startsWith('@') ? 2 : 1
      if (name === '') name = segments.slice(0, nameSegments).join('/')
      if (packageVersion === '') packageVersion = (segments[nameSegments] || '').replace(/_.*$/, '')
    } else {
      const length = nameLength(base)
      if (length) {
        if (name === '') name = base.slice(0, length)
        if (packageVersion === '') packageVersion = base.slice(length + 1)
      }
    }
    if (name !== '' && isExactVersion(packageVersion)) graph.addPackage(key, name, packageVersion)
  }
  const resolve = (name, value) => {
    if (value.startsWith('link:')) return undefined
    return [`${name}@${value}`, `/${name}@${value}`, `/${name}/${value}`, value, `/${value}`].find((candidate) => known.has(candidate))
  }
  for (const key of keys) {
    for (const section of [packages, snapshots]) {
      for (const kind of ['dependencies', 'optionalDependencies']) {
        for (const [name, value] of entriesOf(section[key] && section[key][kind])) graph.addDependency(key, resolve(name, String(value)))
      }
    }
  }
  const importers = entriesOf(lock.importers)
  if (['dependencies', 'devDependencies', 'optionalDependencies'].some((kind) => lock[kind] !== undefined)) importers.push(['.', lock])
  for (const [importer, sections] of importers) {
    const project = `importer:${importer}`
    graph.addProject(project)
    for (const kind of ['dependencies', 'devDependencies', 'optionalDependencies']) {
      for (const [name, value] of entriesOf(sections && sections[kind])) {
        const resolved = typeof value === 'string' ? value : (value && value.version !== undefined ? String(value.version) : '')
        if (resolved !== '') graph.addDependency(project, resolve(name, resolved))
      }
    }
  }
  return graph.records(manifest, true)
}

function scanBun (repo, manifest) {
  const errors = []
  const lock = jsonc.parse(fs.readFileSync(path.join(repo, manifest), 'utf8'), errors, { allowTrailingComma: true })
  if (errors.length) throw new Error(`jsonc-parser: ${jsonc.printParseErrorCode(errors[0].error)} at offset ${errors[0].offset}`)
  const version = lock.lockfileVersion === undefined ? '' : String(lock.lockfileVersion)
  if (version === '') throw new Error('no lockfileVersion')
  if (!/^[0-3]$/.test(version)) throw new Error(`unsupported lockfileVersion ${version}`)
  const packages = lock.packages || {}
  const graph = new LockGraph()
  const parentInstallPath = (key) => {
    const segments = key.split('/')
    let lastNameStart = segments.length - 1
    if (segments.length > 1 && segments[segments.length - 2].startsWith('@')) lastNameStart = segments.length - 2
    return segments.slice(0, lastNameStart).join('/')
  }
  const resolve = (fromKey, dependency) => {
    for (let prefix = fromKey; prefix !== ''; prefix = parentInstallPath(prefix)) {
      if (Object.hasOwn(packages, `${prefix}/${dependency}`)) return `${prefix}/${dependency}`
    }
    return Object.hasOwn(packages, dependency) ? dependency : undefined
  }
  for (const [key, entry] of Object.entries(packages)) {
    if (!Array.isArray(entry)) throw new Error(`packages entry ${key} is not an array`)
    const ident = typeof entry[0] === 'string' ? entry[0] : ''
    const length = nameLength(ident)
    if (!length) throw new Error(`packages entry ${key} has no name@version`)
    const packageVersion = ident.slice(length + 1)
    if (/^(workspace|link|file|portal|root):/.test(packageVersion)) graph.addProject(key)
    else if (isExactVersion(packageVersion)) graph.addPackage(key, ident.slice(0, length), packageVersion)
    const info = entry.find((element) => element && typeof element === 'object' && !Array.isArray(element)) || {}
    for (const kind of ['dependencies', 'optionalDependencies']) {
      for (const dependency of keysOf(info[kind])) graph.addDependency(key, resolve(key, dependency))
    }
  }
  for (const [workspace, info] of entriesOf(lock.workspaces)) {
    const project = `workspace:${workspace}`
    graph.addProject(project)
    const from = workspace === '' ? '' : String((info && info.name) || '')
    for (const kind of ['dependencies', 'devDependencies', 'optionalDependencies']) {
      for (const dependency of keysOf(info && info[kind])) graph.addDependency(project, resolve(from, dependency))
    }
  }
  return graph.records(manifest, true)
}

function main () {
  const [ecosystem, repo, packageJsonList, ...manifests] = process.argv.slice(2)
  const scan = { yarn: scanYarn, pnpm: scanPnpm, bun: scanBun }[ecosystem]
  if (!scan) throw new Error(`unknown ecosystem ${ecosystem}`)
  const packageJsonFiles = fs.readFileSync(packageJsonList, 'utf8').split('\n').filter(Boolean)
  const out = []
  for (const manifest of manifests) {
    try {
      out.push(...scan(repo, manifest, packageJsonFiles))
    } catch (error) {
      process.stderr.write(`${ecosystem} oracle: ${manifest}: ${error.message}\n`)
    }
  }
  process.stdout.write(out.length ? out.join('\n') + '\n' : '')
}

main()
