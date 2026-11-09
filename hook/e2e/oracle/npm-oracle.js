// npm oracle for the Kasper hook e2e test.
//
//   node npm-oracle.js <repo dir> <package-lock.json or npm-shrinkwrap.json path>...
//
// Loads each lockfile with @npmcli/arborist's loadVirtual, the code npm itself
// uses to build its dependency tree from a lockfile (the copy bundled with the
// pinned node image's npm, so nothing is downloaded), and prints what the hook
// is expected to report, as tab-separated records:
//
//   node  package  npm  <name>  <version>  <direct>  <manifest>
//   edge  npm  <name>@<version>  <name>@<version>  <manifest>
//
// Definitions (from the hook's documented behaviour, expressed in arborist's
// terms rather than lockfile paths):
// - package: every node installed in some node_modules folder (it has a
//   parent), except links (workspace symlinks) and nodes without a version.
// - direct: the target of any edge (prod, dev, optional, peer) out of the root
//   or out of a non-link node that is not installed (workspace or file: targets).
// - edge: a non-dev edge from a package to the node arborist resolved it to,
//   unless that node is a link or missing.
// Only the lockfile is copied into a scratch directory, so arborist sees
// exactly what the hook sees (the root comes from the lockfile's "" entry).
// A v1 lockfile has no "" entry: the package.json beside it is copied too,
// and without one no package is known to be direct (direct is left empty).
'use strict'

const fs = require('fs')
const os = require('os')
const path = require('path')
const Arborist = require('/usr/local/lib/node_modules/npm/node_modules/@npmcli/arborist')

const nameOf = (node) => node.packageName || node.name
const idOf = (node) => `${nameOf(node)}@${node.version}`
const isPackage = (node) => !node.isLink && Boolean(node.parent) && node.version !== ''
const isProjectTop = (node) => !node.isLink && !node.parent

async function scan (repo, manifest, out) {
  const scratch = fs.mkdtempSync(path.join(os.tmpdir(), 'npm-oracle-'))
  try {
    fs.copyFileSync(path.join(repo, manifest), path.join(scratch, 'package-lock.json'))
    const legacy = !JSON.parse(fs.readFileSync(path.join(repo, manifest), 'utf8')).packages
    const packageJson = path.join(repo, path.dirname(manifest), 'package.json')
    const directIsKnown = !legacy || fs.existsSync(packageJson)
    if (legacy && directIsKnown) fs.copyFileSync(packageJson, path.join(scratch, 'package.json'))
    const tree = await new Arborist({ path: scratch }).loadVirtual()
    const direct = new Map()
    const edges = new Set()
    let versionless = 0
    for (const node of tree.inventory.values()) {
      if (isPackage(node)) {
        if (!direct.has(idOf(node))) direct.set(idOf(node), false)
      } else if (!node.isLink && node.parent && node.version === '') {
        versionless++
      }
    }
    for (const node of tree.inventory.values()) {
      const top = isProjectTop(node)
      if (!top && !isPackage(node)) continue
      for (const edge of node.edgesOut.values()) {
        const target = edge.to
        if (!target || !isPackage(target)) continue
        if (top) {
          direct.set(idOf(target), true)
        } else if (edge.type !== 'dev') {
          edges.add(`${idOf(node)}\t${idOf(target)}`)
        }
      }
    }
    for (const [id, isDirect] of direct) {
      const at = id.lastIndexOf('@')
      out.push(`node\tpackage\tnpm\t${id.slice(0, at)}\t${id.slice(at + 1)}\t${directIsKnown ? isDirect : ''}\t${manifest}`)
    }
    for (const edge of edges) out.push(`edge\tnpm\t${edge}\t${manifest}`)
    if (versionless) process.stderr.write(`npm oracle: ${manifest}: ${versionless} installed node(s) without a version ignored\n`)
  } finally {
    fs.rmSync(scratch, { recursive: true, force: true })
  }
}

async function main () {
  const [repo, ...manifests] = process.argv.slice(2)
  const out = []
  for (const manifest of manifests) await scan(repo, manifest, out)
  process.stdout.write(out.length ? out.join('\n') + '\n' : '')
}

main().catch((error) => {
  process.stderr.write(`npm oracle: ${error.stack || error}\n`)
  process.exit(1)
})
