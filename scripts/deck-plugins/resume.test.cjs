const {test} = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')

const source = fs.readFileSync(path.join(__dirname,'../../app/src/deck/assets/environment-tab.js'),'utf8')

function mount(mode) {
  const window = new EventTarget()
  const document = new EventTarget()
  let count = 0
  let dispose = () => {}
  const ctx = {
    slots: {inject() {}},
    connection: {reconnect() { count++ }},
    effect(install) { dispose = install() },
  }
  window.__ModuleLoader__ = {load(module) { module.factory(() => ({})).apply(ctx) }}
  vm.runInNewContext(source, {window,document,navigator:{userAgent:'DeepCodeDeck/'+mode}})
  return {window,document,count:() => count,dispose}
}

test('resume before the WebView becomes visible recovers once, then waits for another native resume', () => {
  const page = mount('DroidDeck')
  page.document.visibilityState = 'hidden'
  page.window.dispatchEvent(new Event('deck-workspace-resume'))
  assert.equal(page.count(),0)
  page.document.visibilityState = 'visible'
  page.document.dispatchEvent(new Event('visibilitychange'))
  page.document.dispatchEvent(new Event('visibilitychange'))
  assert.equal(page.count(),1)
  page.window.dispatchEvent(new Event('deck-workspace-resume'))
  assert.equal(page.count(),2)
  page.dispose()
  page.window.dispatchEvent(new Event('deck-workspace-resume'))
  assert.equal(page.count(),2)
})

test('the built-in environment retains its own connection lifecycle', () => {
  const page = mount('Builtin')
  page.document.visibilityState = 'visible'
  page.window.dispatchEvent(new Event('deck-workspace-resume'))
  assert.equal(page.count(),0)
})
