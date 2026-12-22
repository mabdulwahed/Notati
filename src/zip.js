// A small ZIP writer and reader for backups. Files are stored as they are, without compression, because photos and videos are
// already compressed. Contents stay in Blobs, so a large backup is never held in memory.
const LIMIT = 0xffffffff // sizes above this need ZIP64, which this does not write
const UTF8 = 0x0800

const TABLE = Uint32Array.from({ length: 256 }, (_, n) => {
  for (let k = 0; k < 8; k++) n = n & 1 ? 0xedb88320 ^ (n >>> 1) : n >>> 1
  return n >>> 0
})

const PIECE = 4 * 1024 * 1024
async function crc32(blob) {
  let c = 0xffffffff
  for (let at = 0; at < blob.size; at += PIECE) {
    for (const byte of new Uint8Array(await blob.slice(at, at + PIECE).arrayBuffer())) c = TABLE[(c ^ byte) & 0xff] ^ (c >>> 8)
  }
  return (c ^ 0xffffffff) >>> 0
}

// Little-endian numbers: [value, bytes] pairs.
function record(...fields) {
  const out = new Uint8Array(fields.reduce((n, [, size]) => n + size, 0))
  let at = 0
  for (const [value, size] of fields) for (let i = 0; i < size; i++) out[at++] = (value / 2 ** (8 * i)) & 0xff
  return out
}

export class ZipTooLarge extends Error {}

export class ZipWriter {
  parts = []
  directory = []
  offset = 0

  async add(name, blob) {
    const path = new TextEncoder().encode(name)
    const d = new Date()
    const time = (d.getHours() << 11) | (d.getMinutes() << 5) | (d.getSeconds() >> 1)
    const date = ((d.getFullYear() - 1980) << 9) | ((d.getMonth() + 1) << 5) | d.getDate()
    if (this.offset + blob.size > LIMIT - PIECE) throw new ZipTooLarge()
    const common = [[20, 2], [UTF8, 2], [0, 2], [time, 2], [date, 2], [await crc32(blob), 4], [blob.size, 4], [blob.size, 4], [path.length, 2], [0, 2]]
    const local = record([0x04034b50, 4], ...common)
    this.directory.push(record([0x02014b50, 4], [20, 2], ...common, [0, 2], [0, 2], [0, 2], [0, 4], [this.offset, 4]), path)
    this.parts.push(local, path, blob)
    this.offset += local.length + path.length + blob.size
  }

  finish() {
    const count = this.directory.length / 2
    const size = this.directory.reduce((n, p) => n + p.length, 0)
    const end = record([0x06054b50, 4], [0, 2], [0, 2], [count, 2], [count, 2], [size, 4], [this.offset, 4], [0, 2])
    return new Blob([...this.parts, ...this.directory, end], { type: 'application/zip' })
  }
}

export class NotAZip extends Error {}

// Returns a Map of path -> function that gives the file's Blob.
export async function readZip(blob) {
  const tail = new DataView(await blob.slice(Math.max(0, blob.size - 65558)).arrayBuffer())
  let end = tail.byteLength - 22
  while (end >= 0 && tail.getUint32(end, true) !== 0x06054b50) end--
  if (end < 0) throw new NotAZip()
  const count = tail.getUint16(end + 10, true)
  const start = tail.getUint32(end + 16, true)
  const dir = new DataView(await blob.slice(start, start + tail.getUint32(end + 12, true)).arrayBuffer())
  const files = new Map()
  for (let i = 0, at = 0; i < count; i++) {
    if (dir.getUint32(at, true) !== 0x02014b50) throw new NotAZip()
    const method = dir.getUint16(at + 10, true)
    const size = dir.getUint32(at + 20, true)
    const nameLength = dir.getUint16(at + 28, true)
    const header = dir.getUint32(at + 42, true)
    const name = new TextDecoder().decode(new Uint8Array(dir.buffer, at + 46, nameLength))
    files.set(name, async () => {
      const local = new DataView(await blob.slice(header, header + 30).arrayBuffer())
      const from = header + 30 + local.getUint16(26, true) + local.getUint16(28, true)
      const data = blob.slice(from, from + size)
      if (method === 0) return data
      if (method === 8) return new Response(data.stream().pipeThrough(new DecompressionStream('deflate-raw'))).blob() // zipped again by hand
      throw new NotAZip()
    })
    at += 46 + nameLength + dir.getUint16(at + 30, true) + dir.getUint16(at + 32, true)
  }
  return files
}
