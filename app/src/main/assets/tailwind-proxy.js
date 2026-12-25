// Perantara antara Limone dan server Tailwind. Satu jawaban server bisa 23 ribu saran (5 MB),
// jadi disimpan di sini dan hanya yang cocok dengan ketikan yang diteruskan.
'use strict'
const { spawn } = require('child_process')
const LIMIT = 150

const child = spawn(process.execPath, [process.argv[2], '--stdio'], { stdio: ['pipe', 'pipe', 'inherit'] })
child.on('exit', (code) => process.exit(code || 0))
process.stdin.on('end', () => { child.kill(); process.exit(0) })

function reader(stream, handle) {
  let chunks = [], size = 0, need = -1
  stream.on('data', (data) => {
    chunks.push(data)
    size += data.length
    while (size >= need) {
      const buffer = Buffer.concat(chunks)
      const head = buffer.indexOf('\r\n\r\n')
      if (head < 0) { chunks = [buffer]; need = -1; return }
      const length = Number(/Content-Length: *(\d+)/i.exec(buffer.subarray(0, head).toString())[1])
      const end = head + 4 + length
      if (buffer.length < end) { chunks = [buffer]; need = end; return }
      chunks = [buffer.subarray(end)]
      size = chunks[0].length
      need = -1
      handle(JSON.parse(buffer.subarray(head + 4, end).toString()))
    }
  })
}

function write(stream, message) {
  const body = Buffer.from(JSON.stringify(message))
  stream.write(`Content-Length: ${body.length}\r\n\r\n`)
  stream.write(body)
}

const toServer = (message) => write(child.stdin, message)
const toClient = (message) => write(process.stdout, message)

const documents = new Map() // uri -> baris
const pending = new Map() // id permintaan -> keterangan
let cache = null // daftar kelas proyek; sama di semua posisi className
const CLASSES = /(\bclass(Name)?\s*=\s*\{?\s*(["'`])(?:(?!\3).)*$)|(@apply\s[^;{}]*$)/
let ownId = 0

function change(uri, edit) {
  if (!edit.range) return documents.set(uri, edit.text.split('\n'))
  const lines = documents.get(uri)
  if (!lines) return
  const { start, end } = edit.range
  const text = (lines[start.line] || '').slice(0, start.character) + edit.text +
    (lines[end.line] || '').slice(end.character)
  lines.splice(start.line, end.line - start.line + 1, ...text.split('\n'))
}

const lineAt = (uri, line) => ((documents.get(uri) || [])[line] || '').replace(/\r$/, '')

function rank(text, typed) {
  if (text.startsWith(typed)) return 0
  if (text.includes(typed)) return 1
  let at = 0
  for (const c of text) if (c === typed[at]) at++
  return at >= typed.length ? 2 : -1
}

function filtered(items, start, line, character, typed) {
  const needle = typed.toLowerCase()
  const found = []
  for (const item of items) {
    const score = needle ? rank((item.filterText || item.label).toLowerCase(), needle) : 0
    if (score >= 0) found.push([score, item.sortText || item.label, item])
  }
  found.sort((a, b) => a[0] - b[0] || (a[1] < b[1] ? -1 : a[1] > b[1] ? 1 : 0))
  const range = { start: { line, character: start }, end: { line, character } }
  return {
    isIncomplete: true,
    items: found.slice(0, LIMIT).map(([, , item]) =>
      item.textEdit ? { ...item, textEdit: { newText: item.textEdit.newText, range } } : item)
  }
}

/** Kata kelas di depan kursor; null bila bukan daftar kelas atau perlu jawaban khusus server. */
function word(uri, position) {
  const before = lineAt(uri, position.line).slice(0, position.character)
  if (!CLASSES.test(before)) return null
  const typed = /[^\s"'`{}]*$/.exec(before)[0]
  // Nilai bebas dan opasitas ("bg-[", "bg-red-500/") punya daftar sendiri
  return /[\[\]()\/]/.test(typed) ? null : { typed, start: before.length - typed.length }
}

function fromCache(uri, position) {
  const at = word(uri, position)
  if (!cache || !at || cache.ext !== uri.split('.').pop()) return null
  // Daftar lama tetap dipakai, lalu diperbarui di belakang layar
  if (Date.now() - cache.time > 60000) load(uri, position)
  // Setelah "hover:" yang disaring hanya bagian sesudah titik dua
  const colon = at.typed.lastIndexOf(':') + 1
  return filtered(cache.items, at.start + colon, position.line, position.character, at.typed.slice(colon))
}

function remember(uri, items) {
  cache = { ext: uri.split('.').pop(), items, time: Date.now() }
}

/** Permintaan milik perantara sendiri, supaya daftar sudah siap sebelum pengguna mengetik. */
function load(uri, position) {
  if (cache) cache.time = Date.now()
  const id = `limone-${++ownId}`
  pending.set(id, { uri, position, own: true })
  toServer({ jsonrpc: '2.0', id, method: 'textDocument/completion', params: { textDocument: { uri }, position } })
}

/** Posisi tepat sesudah tanda kutip className pertama di file. */
function firstClassList(uri) {
  const lines = documents.get(uri) || []
  for (let line = 0; line < lines.length; line++) {
    const found = /\bclass(Name)?\s*=\s*\{?\s*["'`]/.exec(lines[line])
    if (found) return { line, character: found.index + found[0].length }
  }
  return null
}

let warming = null // file yang menunggu daftar pertama
function warm() {
  if (cache || !warming) return
  const position = firstClassList(warming)
  if (position) load(warming, position)
}

reader(process.stdin, (message) => {
  const { method, params, id } = message
  if (method === 'textDocument/didOpen') {
    documents.set(params.textDocument.uri, params.textDocument.text.split('\n'))
    toServer(message)
    warming = params.textDocument.uri
    // Server perlu waktu memuat proyek, jadi dicoba beberapa kali
    ;[500, 3000, 8000].forEach((delay) => setTimeout(warm, delay))
    return
  } else if (method === 'textDocument/didChange') {
    params.contentChanges.forEach((edit) => change(params.textDocument.uri, edit))
  } else if (method === 'textDocument/didClose') {
    documents.delete(params.textDocument.uri)
  } else if (method === 'initialize') {
    pending.set(id, { initialize: true })
  } else if (method === 'textDocument/completion') {
    const uri = params.textDocument.uri
    const hit = fromCache(uri, params.position)
    if (hit) return toClient({ jsonrpc: '2.0', id, result: hit })
    pending.set(id, { uri, position: params.position })
  }
  toServer(message)
})

reader(child.stdout, (message) => {
  // Diagnostik Tailwind akan menghapus garis error TypeScript di sora, jadi dibuang
  if (message.method === 'textDocument/publishDiagnostics') return
  const request = message.method ? null : pending.get(message.id)
  if (request) {
    pending.delete(message.id)
    const result = message.result
    if (request.initialize && result) {
      // Hanya saran; hover dan lainnya tetap milik server bahasa utama
      const { textDocumentSync, completionProvider } = result.capabilities
      result.capabilities = {
        textDocumentSync,
        completionProvider: completionProvider || { resolveProvider: true }
      }
    } else if (result) {
      const items = Array.isArray(result) ? result : result.items
      if (items && items.length) {
        const { uri, position } = request
        // Hanya daftar lengkap yang disimpan, bukan daftar khusus seperti isi "bg-["
        if (items.length > 1000 && word(uri, position)) remember(uri, items)
        const edit = items[0].textEdit
        const range = edit && (edit.range || edit.insert)
        const start = range ? range.start.character : position.character
        const typed = lineAt(uri, position.line).slice(start, position.character)
        message.result = filtered(items, start, position.line, position.character, typed)
      }
    }
  }
  if (!request || !request.own) toClient(message)
})
