import { describe, expect, it } from 'vitest'
import { fromB64url, open, seal, toB64url } from './unlock'

const prf = (fill: number) => new Uint8Array(32).fill(fill)

describe('passkey envelope of the passphrase', () => {
  it('base64url goes and comes back, without padding nor + and /', () => {
    const bytes = new Uint8Array([0, 251, 255, 62, 63, 1, 2])
    const s = toB64url(bytes)
    expect(s).toMatch(/^[A-Za-z0-9_-]+$/)
    expect(Array.from(fromB64url(s))).toEqual(Array.from(bytes))
  })

  it('the same passkey secret opens the passphrase, of that account only', async () => {
    const e = await seal(prf(7), 'ada@example.com', 'the wallet passphrase')
    expect(e.ciphertext).not.toContain('passphrase')
    expect(await open(prf(7), 'ada@example.com', e)).toBe('the wallet passphrase')
    await expect(open(prf(8), 'ada@example.com', e)).rejects.toThrow()
    await expect(open(prf(7), 'eve@example.com', e)).rejects.toThrow()
  })

  it('every envelope has its own IV', async () => {
    const a = await seal(prf(1), 'x@example.com', 'same')
    const b = await seal(prf(1), 'x@example.com', 'same')
    expect(a.iv).not.toBe(b.iv)
    expect(a.ciphertext).not.toBe(b.ciphertext)
  })
})
