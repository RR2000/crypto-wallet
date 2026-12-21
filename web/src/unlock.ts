// Unlocking the wallet without typing the passphrase. The keys stay encrypted with the passphrase, as always; what
// changes is who keeps the passphrase for you:
// - a passkey (WebAuthn with the PRF extension): the passkey gives the browser a secret that never leaves it, the
//   browser derives an AES key from it and encrypts the passphrase. The server stores only that ciphertext, the id of
//   the passkey and the salt: without the passkey nobody, the server included, can read the passphrase. The passkey
//   does not sign in here (the login is Zitadel's): it only unlocks.
// - "remember on this device": the passphrase encrypted with a key that the browser keeps in IndexedDB and cannot
//   export, for 30 days, on this device only. A script running on the open page could use it, as it could use a
//   passphrase typed in.
// The passphrase always works and stays the way back. A new passphrase removes the passkeys (the server does it) and
// what this device remembers (here): they keep the old one.

const INFO = new TextEncoder().encode('crypto-wallet passphrase v1')
export const REMEMBER_DAYS = 30

export class NoPrfError extends Error {
  constructor() {
    super('This passkey cannot unlock the wallet: the browser or the device does not support the PRF extension of '
      + 'passkeys. Nothing was saved here and the passphrase keeps working (the device may still list the passkey: it '
      + 'can be deleted there). It works with an iPhone or iPad with iOS 18 or later, Safari on a Mac with macOS 15 '
      + 'or later, and Chrome (desktop, and Android with Google Password Manager).')
    this.name = 'NoPrfError'
  }
}

// --- base64url and the envelope (pure functions, tested with vitest) -------------------------------------------

export function toB64url(bytes: ArrayBuffer | Uint8Array): string {
  const u = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes)
  let s = ''
  for (const b of u) s += String.fromCharCode(b)
  return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}

export function fromB64url(s: string): Uint8Array<ArrayBuffer> {
  const b = atob(s.replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((s.length + 3) % 4))
  const out = new Uint8Array(new ArrayBuffer(b.length))
  for (let i = 0; i < b.length; i++) out[i] = b.charCodeAt(i)
  return out
}

function random(n: number): Uint8Array<ArrayBuffer> {
  return crypto.getRandomValues(new Uint8Array(new ArrayBuffer(n)))
}

async function keyFromPrf(prf: ArrayBuffer | Uint8Array): Promise<CryptoKey> {
  const raw = await crypto.subtle.importKey('raw', prf instanceof Uint8Array ? prf.slice() : prf, 'HKDF', false, ['deriveKey'])
  return crypto.subtle.deriveKey({ name: 'HKDF', hash: 'SHA-256', salt: new Uint8Array(0), info: INFO }, raw,
    { name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt'])
}

export interface Envelope {
  iv: string
  ciphertext: string
}

/** The passphrase encrypted with a key derived from the PRF secret; bound to the account (AES-GCM additional data). */
export async function seal(prf: ArrayBuffer | Uint8Array, account: string, passphrase: string): Promise<Envelope> {
  const iv = random(12)
  const ct = await crypto.subtle.encrypt({ name: 'AES-GCM', iv, additionalData: new TextEncoder().encode(account) },
    await keyFromPrf(prf), new TextEncoder().encode(passphrase))
  return { iv: toB64url(iv), ciphertext: toB64url(ct) }
}

/** The passphrase back; throws if the secret or the account is not the one of the envelope. */
export async function open(prf: ArrayBuffer | Uint8Array, account: string, e: Envelope): Promise<string> {
  const pt = await crypto.subtle.decrypt(
    { name: 'AES-GCM', iv: fromB64url(e.iv), additionalData: new TextEncoder().encode(account) },
    await keyFromPrf(prf), fromB64url(e.ciphertext))
  return new TextDecoder().decode(pt)
}

// --- passkeys (WebAuthn PRF) -------------------------------------------------------------------------------------

export interface UnlockKey extends Envelope {
  id: string
  label: string
  credentialId: string
  prfSalt: string
  createdAt: string
}

/** the PRF part of the WebAuthn types, not in every TypeScript DOM library yet */
interface PrfOutputs {
  enabled?: boolean
  results?: { first?: ArrayBuffer }
}

function prfOf(credential: PublicKeyCredential): PrfOutputs {
  return ((credential.getClientExtensionResults() as unknown as Record<string, unknown>).prf ?? {}) as PrfOutputs
}

export function passkeysAvailable(): boolean {
  return typeof window !== 'undefined' && typeof window.PublicKeyCredential === 'function' && !!navigator.credentials
}

/** The relying party of the passkeys: the host of the wallet (e.g. wallet.raoulrondinella.dev). */
function rpId(): string {
  return window.location.hostname
}

function prfInputs(value: unknown): AuthenticationExtensionsClientInputs {
  return { prf: value } as unknown as AuthenticationExtensionsClientInputs
}

/** What the server keeps for a passkey that unlocks. */
export type NewUnlockKey = { credentialId: string; prfSalt: string } & Envelope

/** A passkey just registered on the device that has not given its PRF secret yet (see confirmPasskey). */
export interface PendingPasskey {
  credentialId: string
  prfSalt: string
}

/**
 * A new passkey for this account, made to unlock: registered on the device and asked for its PRF secret, which
 * encrypts the passphrase. Most authenticators give the secret only when they sign, so the browser asks once more
 * right away; Safari may refuse a second prompt without a new click: then `pending` comes back and the page asks for
 * that click (confirmPasskey). NoPrfError when the passkey has no PRF.
 */
export async function createPasskey(account: string, passphrase: string, existing: string[]):
  Promise<{ made: NewUnlockKey } | { pending: PendingPasskey }> {
  const salt = random(32)
  const created = (await navigator.credentials.create({
    publicKey: {
      rp: { id: rpId(), name: 'Crypto Wallet' },
      user: { id: random(16), name: account, displayName: `Crypto Wallet (${account})` },
      challenge: random(32),
      pubKeyCredParams: [{ type: 'public-key', alg: -7 }, { type: 'public-key', alg: -257 }],
      authenticatorSelection: { residentKey: 'preferred', userVerification: 'required' },
      excludeCredentials: existing.map((id) => ({ type: 'public-key' as const, id: fromB64url(id) })),
      extensions: prfInputs({ eval: { first: salt } }),
    },
  })) as PublicKeyCredential | null
  if (!created) throw new Error('No passkey was created.')
  const prf = prfOf(created)
  if (prf.enabled === false) throw new NoPrfError()
  const pending = { credentialId: toB64url(created.rawId), prfSalt: toB64url(salt) }
  const secret = prf.results?.first
  if (secret) return { made: { ...pending, ...(await seal(secret, account, passphrase)) } }
  try {
    return { made: await confirmPasskey(pending, account, passphrase) }
  } catch (e) {
    if (e instanceof Error && e.name === 'NotAllowedError') return { pending }
    throw e
  }
}

/** The second step of createPasskey: the passkey signs once and gives its PRF secret. */
export async function confirmPasskey(p: PendingPasskey, account: string, passphrase: string): Promise<NewUnlockKey> {
  const asserted = (await navigator.credentials.get({
    publicKey: {
      rpId: rpId(),
      challenge: random(32),
      allowCredentials: [{ type: 'public-key', id: fromB64url(p.credentialId) }],
      userVerification: 'required',
      extensions: prfInputs({ eval: { first: fromB64url(p.prfSalt) } }),
    },
  })) as PublicKeyCredential | null
  const secret = asserted ? prfOf(asserted).results?.first : undefined
  if (!secret) throw new NoPrfError()
  return { ...p, ...(await seal(secret, account, passphrase)) }
}

/** The passphrase from one of the passkeys of the account (the browser asks which). */
export async function passphraseFromPasskey(account: string, keys: UnlockKey[]): Promise<string> {
  if (keys.length === 0) throw new Error('No passkey unlocks this wallet yet.')
  const byCredential: Record<string, { first: Uint8Array<ArrayBuffer> }> = {}
  for (const k of keys) byCredential[k.credentialId] = { first: fromB64url(k.prfSalt) }
  const asserted = (await navigator.credentials.get({
    publicKey: {
      rpId: rpId(),
      challenge: random(32),
      allowCredentials: keys.map((k) => ({ type: 'public-key' as const, id: fromB64url(k.credentialId) })),
      userVerification: 'required',
      extensions: prfInputs({ evalByCredential: byCredential }),
    },
  })) as PublicKeyCredential | null
  if (!asserted) throw new Error('No passkey was used.')
  const key = keys.find((k) => k.credentialId === toB64url(asserted.rawId))
  const secret = prfOf(asserted).results?.first
  if (!key) throw new Error('This passkey does not unlock this wallet.')
  if (!secret) throw new NoPrfError()
  try {
    return await open(secret, account, key)
  } catch {
    throw new Error('This passkey does not unlock this wallet.')
  }
}

// --- remember on this device (IndexedDB, a key that cannot be exported) ------------------------------------------

interface Remembered {
  key: CryptoKey
  iv: Uint8Array<ArrayBuffer>
  ciphertext: ArrayBuffer
  until: number
}

function store<T>(mode: IDBTransactionMode, job: (s: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open('crypto-wallet', 1)
    req.onupgradeneeded = () => req.result.createObjectStore('remember')
    req.onerror = () => reject(req.error)
    req.onsuccess = () => {
      const db = req.result
      const tx = db.transaction('remember', mode)
      const r = job(tx.objectStore('remember'))
      tx.oncomplete = () => { db.close(); resolve(r.result) }
      tx.onerror = () => { db.close(); reject(tx.error) }
    }
  })
}

/** Keeps the passphrase of this account on this device for REMEMBER_DAYS. */
export async function rememberOnDevice(account: string, passphrase: string): Promise<void> {
  const key = await crypto.subtle.generateKey({ name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt'])
  const iv = random(12)
  const ciphertext = await crypto.subtle.encrypt({ name: 'AES-GCM', iv, additionalData: new TextEncoder().encode(account) },
    key, new TextEncoder().encode(passphrase))
  const entry: Remembered = { key, iv, ciphertext, until: Date.now() + REMEMBER_DAYS * 24 * 3600 * 1000 }
  await store('readwrite', (s) => s.put(entry, account))
}

/** Until when this device remembers the passphrase of the account (null: it does not). */
export async function rememberedUntil(account: string): Promise<Date | null> {
  try {
    const e = await store<Remembered | undefined>('readonly', (s) => s.get(account))
    return e && e.until > Date.now() ? new Date(e.until) : null
  } catch {
    return null
  }
}

/** The remembered passphrase, or '' (none, expired, storage not available). */
export async function recallFromDevice(account: string): Promise<string> {
  try {
    const e = await store<Remembered | undefined>('readonly', (s) => s.get(account))
    if (!e) return ''
    if (e.until <= Date.now()) {
      await forgetDevice(account)
      return ''
    }
    const pt = await crypto.subtle.decrypt({ name: 'AES-GCM', iv: e.iv, additionalData: new TextEncoder().encode(account) },
      e.key, e.ciphertext)
    return new TextDecoder().decode(pt)
  } catch {
    return ''
  }
}

export async function forgetDevice(account: string): Promise<void> {
  try {
    await store('readwrite', (s) => s.delete(account))
  } catch {
    // storage not available: nothing remembered
  }
}
