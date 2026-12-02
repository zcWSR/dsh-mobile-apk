// Run inside the guest with a web profile path and an absolute plugin package directory.
const fs = require('node:fs')
const path = require('node:path')
const [profile, packages] = process.argv.slice(2)
if (!path.isAbsolute(profile) || !path.isAbsolute(packages)) throw Error('Absolute paths required')
const manifestFile = path.join(profile, 'package.json')
const patchFile = path.join(profile, 'cordis.patch.yml')
const manifest = fs.readFileSync(manifestFile, 'utf8')
const definition = JSON.parse(manifest)
const original = fs.readFileSync(patchFile, 'utf8')
const marker = '# DeepCode DroidDeck mobile UI'
const fragment = [
  marker,
  '- insert:',
  '    - id: deck-web-compat',
  "      name: '@dsh-android/dsh-host-web-compat'",
  '      config:',
  '        droidDeckWebView: true',
  '    - id: deck-ui-responsive',
  "      name: '@dsh-android/dsh-client-ui-responsive'",
].join('\n')
if (original.includes(marker) && !original.includes(fragment)) throw Error('Managed patch was edited')
const pkgNames = ['dsh-host-web-compat','dsh-client-ui-responsive']
const scope = path.join(profile, 'node_modules', '@dsh-android')
fs.mkdirSync(scope, {recursive:true})
for (const name of pkgNames) {
  const src = path.join(packages,name)
  const pkg = JSON.parse(fs.readFileSync(path.join(src,'package.json'),'utf8'))
  const entry = path.join(scope,name)
  if (pkg.name !== '@dsh-android/'+name) throw Error('Unexpected package '+name)
  const prior = fs.lstatSync(entry, {throwIfNoEntry:false})
  if (prior && (!prior.isSymbolicLink() || fs.realpathSync(entry)!==fs.realpathSync(src))) throw Error('Existing package: '+entry)
  const spec = 'file:'+src
  if (definition.dependencies?.[pkg.name] && definition.dependencies[pkg.name]!==spec) throw Error('Existing dependency: '+pkg.name)
  definition.dependencies ??= {}
  definition.dependencies[pkg.name]=spec
}
for (const name of pkgNames) {
  const entry=path.join(scope,name)
  if (!fs.existsSync(entry)) fs.symlinkSync(path.join(packages,name),entry)
}
function replace(file, previous, data) {
  if (previous === data) return
  if (fs.readFileSync(file, 'utf8') !== previous) throw Error('Profile changed: '+file)
  const tmp=file+'.deck-'+process.pid
  fs.writeFileSync(tmp,data,{mode:0o600, flag:'wx'}); fs.renameSync(tmp,file)
}
replace(manifestFile, manifest, JSON.stringify(definition,null,2)+'\n')
if (!original.includes(fragment)) {
  const content = original.split('\n').filter(line => !/^\s*(?:#|$)/.test(line)).join('\n')
  const body = content.trim() === '[]' ? original.replace(/^[ \t]*\[\][ \t]*$/m, '') : original
  replace(patchFile,original,body.trimEnd()+'\n'+fragment+'\n')
}
