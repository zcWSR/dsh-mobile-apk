import {readFileSync} from 'node:fs'
import {homedir} from 'node:os'
import {join} from 'node:path'
import {connect} from 'node:tls'

export function connectDisplayTools() {
  const file = join(homedir(), '.local/state/dsh-deck-client/display-endpoint.json')
  const endpoint = JSON.parse(readFileSync(file, 'utf8'))
  const certificate = Buffer.from(endpoint.certificate, 'base64')
  const key = Buffer.from(endpoint.key, 'base64')
  if (key.length !== 32) throw Error('Invalid display tool pairing')
  const socket = connect({
    host: '127.0.0.1', port: endpoint.port, servername: 'localhost',
    ca: '-----BEGIN CERTIFICATE-----\n' + endpoint.certificate + '\n-----END CERTIFICATE-----',
    rejectUnauthorized: true,
    checkServerIdentity: (_, peer) => peer.raw.equals(certificate) ? undefined : Error('Display tool host changed')
  })
  socket.write(key)
  return socket
}
