// Called from the owning engine's bootstrap, under its normal profile identity.
function installEnvironmentTab(home, source) {
  const fs = require('node:fs')
  const path = require('node:path')
  const profile = path.join(home, 'profiles/web')
  const name = '@dsh-android/deck-environment'
  const pkg = path.join(profile, 'node_modules', name)
  const descriptor = {name, version:'1.0.0', main:'index.cjs',exports:{'.':'./index.cjs','./client':'./client.js','./package.json':'./package.json'},dsh:{client:{inject:['@deepseek-ai/dsh-client-ui-settings-plugins'],platform:'web'}}}
  function write(file, content) {
    if (fs.existsSync(file) && fs.readFileSync(file,'utf8') === content) return
    const tmp = file + '.tmp-' + process.pid
    fs.writeFileSync(tmp, content, {mode:0o600})
    fs.renameSync(tmp,file)
  }
  fs.mkdirSync(pkg, {recursive:true})
  write(path.join(pkg,'client.js'),source)
  write(path.join(pkg,'index.cjs'),'exports.apply = function () {}\n')
  const entries = [[name,'deck-environment-settings']]
  if (typeof displayEndpoint !== 'undefined') {
    const reportName = '@dsh-android/deck-work-reports'
    const reportDir = path.join(profile, 'node_modules', reportName)
    fs.mkdirSync(path.join(reportDir, 'lib'), {recursive:true})
    write(path.join(reportDir,'package.json'), JSON.stringify({name:reportName,version:'1.0.0',type:'module',main:'./lib/index.js'}))
    for (const [file, code] of Object.entries(reportSources)) write(path.join(reportDir,file),code)
    write(path.join(reportDir,'lib/index.js'),reportPlugin)
    write(path.join(reportDir,'lib/display-connector.js'),displayConnector)
    entries.push([reportName,'deck-work-reports'])
    const toolsName = '@dsh-android/deck-display-tools'
    entries.push([toolsName, 'deck-display-tools'])
    const toolsDir = path.join(profile,'node_modules',toolsName)
    fs.mkdirSync(path.join(toolsDir, 'lib'), {recursive:true})
    write(path.join(stateDir, 'display-endpoint.json'), JSON.stringify(displayEndpoint))
    const peers = path.join(toolsDir, 'node_modules/@deepseek-ai')
    fs.mkdirSync(peers, {recursive:true})
    const toolsPeer = path.join(install, 'node_modules/@deepseek-ai/dsh-tools')
    const peerLink = path.join(peers, 'dsh-tools')
    if (!fs.existsSync(peerLink) || fs.realpathSync(peerLink) !== fs.realpathSync(toolsPeer)) {
      const temp = peerLink + '.' + process.pid
      fs.symlinkSync(toolsPeer, temp)
      fs.renameSync(temp, peerLink)
    }
    write(path.join(toolsDir, 'package.json'), JSON.stringify({name:toolsName,version:'1.0.0',type:'module',main:'./lib/index.js'}))
    for (const [file, source] of Object.entries(displayToolSources)) {
      write(path.join(toolsDir, file), source)
    }
    write(path.join(toolsDir, 'lib/display-connector.js'), displayConnector)
  }
  write(path.join(pkg,'package.json'),JSON.stringify(descriptor,null,2)+'\n')
  const patch = path.join(profile,'cordis.patch.yml')
  const previous = fs.existsSync(patch) ? fs.readFileSync(patch,'utf8') : ''
  let updated = previous
  for (const [plugin,id] of entries) {
    const entry = "- insert:\n    - id: "+id+"\n      name: '"+plugin+"'"
    if (updated.includes(entry)) continue
    if (updated.includes(id)) throw Error('Tool or settings entry already customized: '+id)
    const content = updated.split('\n').filter(line=>!/^\s*(?:#|$)/.test(line)).join('\n').trim()
    const prefix = content === '[]' ? updated.replace(/^[ \t]*\[\][ \t]*$/m,'') : updated
    updated=prefix.trimEnd()+'\n'+entry+'\n'
  }
  write(patch, updated)
}

// Visibility changes apply to the exact upstream v0.3.3 release bundled for rc.5.
// Its single browser bundle is pinned by digest. Keep the original components and hooks.
function adaptMobileSettings(home) {
  const fs=require('node:fs'), path=require('node:path'), crypto=require('node:crypto')
  const pkg=path.join(home,'profiles/web/node_modules/@dsh-android/dsh-client-ui-responsive')
  if(!fs.existsSync(path.join(pkg,'lib/client.js'))) return
  const owned=fs.realpathSync(pkg)
  if(!owned.startsWith(path.join(path.dirname(home),'.local/share/dsh-deck/plugins')+'/')) return
  const file=path.join(owned,'lib/client.js')
  const current=fs.readFileSync(file,'utf8')
  const digest = text => crypto.createHash('sha256').update(text).digest('hex')
  let original=current
  // Migrate only our exact first conditional release. Recheck the pristine digest below.
  if (digest(current) === '2b1d7e09261acc3ee79b03208567b03ea76b9368f4eec0ba78d18e4d3bc8d383') {
    original=current.split('\n').filter(line => !line.includes('const deckSettingsMode = ') &&
      line.trim() !== 'if (deckSettingsMode) return;').join('\n')
      .replaceAll('if (!deckSettingsMode) ctx.slots.inject','ctx.slots.inject')
      .replaceAll('!deckSettingsMode && ','')
      .replace('deckSettingsMode ? tr$2("重新载入当前 DSH 页面。","Reload the current DSH page.") : ','')
  }
  // Undo just our previous four whole-panel substitutions before checking the upstream digest.
  if(original.includes('function deckSettingsPanel(')) {
    original=original.replace(/\nfunction deckSettingsPanel\(original, kind\)[\s\S]*?(?=\n\t\tlet react_jsx_runtime)/,'')
      .replace(/deckSettingsPanel\((DevSection|ApkUpdateSection|LinuxEnvironmentSection|PhoneControlSection),"\w+"\)/g,'$1')
  }
  if(digest(original)!=='f43fe5e2f129bff5654f5ac7970568faad094c250daa5ac7b55aa299f12df55c') return
  const lines=original.split('\n')
  lines[8]+='\n\t\tconst deckSettingsMode = /DeepCodeDeck\\/DroidDeck\\b/.test(navigator.userAgent);'
  // Mark complete JSX children as conditional without substituting their renderers.
  const hide=(...numbers)=>{for(const n of numbers) lines[n-1]=lines[n-1].replace(/^(\s*)/,'$1!deckSettingsMode && ')}
  for (const n of [33682,33701,33707,33713]) {
    // APK update, nested Linux settings, nested Linux sidebar and main-panel contributions.
    lines[n-1]=lines[n-1].replace('ctx.slots.inject','if (!deckSettingsMode) ctx.slots.inject')
  }
  // Developer options: keep the slot, refresh, log switch, real receipts and explanatory log note.
  hide(7441,7460,7466,7478,7511,7535,7570,7608,7613,7621,7650,7655)
  lines[7256]+='\n\t\t\t\tif (deckSettingsMode) return;'
  lines[7454]=lines[7454].replace('children: tr$2(', 'children: deckSettingsMode ? tr$2("重新载入当前 DSH 页面。","Reload the current DSH page.") : tr$2(')
  // System Accessibility and Shizuku settings remain upstream. Agent screen controls
  // require the built-in native-control service and have no DD provider yet.
  hide(9699,9745,9747)
  // Retain the upstream diagnostics panel and its status/connection tools in DD.
  // These children depend on the built-in screen host or its agent audit runtime.
  hide(9384,9473,9494)
  lines[9436-1]=lines[9436-1].replace('view === "advanced" ?', '!deckSettingsMode && view === "advanced" ?')
  lines[9746-1]=lines[9746-1].replace('!scaleRead.readable ?', 'deckSettingsMode ? tr$2("查看虚拟屏和 Shizuku 的状态，维护连接。","View virtual screen and Shizuku status and manage the connection.") : !scaleRead.readable ?')
  for (const n of [9191,9202]) lines[n-1]=lines[n-1].replace('a11y.readable &&','!deckSettingsMode && a11y.readable &&')
  const out=lines.join('\n')
  const tmp=file+'.tmp-'+process.pid
  fs.writeFileSync(tmp,out,{mode:0o600}); fs.renameSync(tmp,file)
}
