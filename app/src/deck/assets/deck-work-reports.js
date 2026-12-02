import {mkdirSync, readdirSync, readFileSync, renameSync, unlinkSync, writeFileSync} from 'node:fs'
import {homedir} from 'node:os'
import {join} from 'node:path'
import {randomUUID} from 'node:crypto'
import {installSharedNotifications} from './shared-notifications.js'
import {connectDisplayTools} from './display-connector.js'

function deliver(frame) {
  return new Promise((resolve, reject) => {
    const socket = connectDisplayTools()
    const parts = []
    let received = 0
    socket.setTimeout(6000, () => socket.destroy(Error('report acknowledgement timed out')))
    socket.on('error', reject)
    socket.on('close', () => reject(Error('report connection closed')))
    socket.on('data', part => {
      received += part.length
      if (received > 1024) return socket.destroy(Error('oversized report response'))
      parts.push(part)
      const data = Buffer.concat(parts)
      if (received < 4 || received < 4 + data.readUInt32BE()) return
      try {
        if (JSON.parse(data.subarray(4).toString()).ok !== true) throw Error('report not accepted')
        resolve()
      } catch (error) { reject(error) }
      socket.destroy()
    })
    const size = Buffer.alloc(4)
    size.writeUInt32BE(frame.length)
    socket.write(Buffer.concat([size,frame]))
  })
}

export function apply(ctx) {
  const dir = join(homedir(), '.local/state/dsh-deck-client/reports')
  mkdirSync(dir, {recursive:true, mode:0o700})
  let draining = false, disposed = false, timer, delay = 2000
  async function drain() {
    if (draining || disposed) return
    draining = true
    try {
      for (const file of readdirSync(dir).filter(f => /^\d+-[0-9a-f-]{36}\.json$/.test(f)).sort()) {
        if (disposed) return
        const path = join(dir, file)
        await deliver(readFileSync(path))
        unlinkSync(path)
        delay = 2000
      }
    } catch {
      if (!disposed) timer = setTimeout(wake, delay).unref()
      delay = Math.min(delay * 2, 60000)
    } finally { draining = false }
    // Reports can arrive while awaiting an acknowledgement for an earlier batch.
    if (!disposed && !timer && readdirSync(dir).some(f => f.endsWith('.json'))) queueMicrotask(drain)
  }
  function wake() {
    clearTimeout(timer)
    timer = undefined
    void drain()
  }
  const projection = installSharedNotifications(ctx, {logger:console, onReport(entry) {
    const callId = randomUUID()
    const file = join(dir, Date.now() + '-' + callId + '.json')
    entry.title = String(entry.title || '').slice(0,256)
    entry.body = String(entry.body || '').slice(0,6000)
    entry.presentedFiles = (entry.presentedFiles || []).map(s => String(s).slice(0,180))
    const frame = {protocolVersion:1,method:'execute',operation:'postWorkReport',epoch:'0',callId,args:entry}
    writeFileSync(file + '.tmp', JSON.stringify(frame), {mode:0o600})
    renameSync(file + '.tmp', file)
    wake()
  }})
  wake()
  ctx.on('dispose', () => { disposed = true; clearTimeout(timer); projection.dispose() })
}
