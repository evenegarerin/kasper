'use strict'

const fs = require('fs')
const path = require('path')
const npa = require('/usr/local/lib/node_modules/npm/node_modules/npm-package-arg')
const semver = require('/usr/local/lib/node_modules/npm/node_modules/semver')

const SECTIONS = ['dependencies', 'devDependencies', 'optionalDependencies', 'peerDependencies']
const REGISTRY_TYPES = new Set(['version', 'range', 'tag'])

function declaration (name, spec) {
  let parsed
  try {
    parsed = npa.resolve(name, spec, '/nonexistent')
  } catch (error) {
    return null
  }
  if (parsed.type === 'alias') parsed = parsed.subSpec
  if (!REGISTRY_TYPES.has(parsed.type)) return null
  const version = parsed.type === 'version' ? semver.valid(parsed.fetchSpec, true) : ''
  return { name: parsed.name, version: version || '' }
}

function scan (repo, manifest, records) {
  let document
  try {
    document = JSON.parse(fs.readFileSync(path.join(repo, manifest), 'utf8'))
  } catch (error) {
    process.stderr.write(`npm manifest oracle: ${manifest}: ${error.message}\n`)
    return
  }
  if (document === null || typeof document !== 'object' || Array.isArray(document)) return
  for (const section of SECTIONS) {
    const table = document[section]
    if (table === null || typeof table !== 'object' || Array.isArray(table)) continue
    for (const [name, spec] of Object.entries(table)) {
      if (typeof spec !== 'string') continue
      const found = declaration(name, spec)
      if (found) records.push(`node\tpackage\tnpm\t${found.name}\t${found.version}\ttrue\t${manifest}`)
    }
  }
}

const [repo, ...manifests] = process.argv.slice(2)
const records = []
for (const manifest of manifests) scan(repo, manifest, records)
process.stdout.write(records.map((record) => record + '\n').join(''))
