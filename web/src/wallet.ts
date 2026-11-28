// The user's wallet: the accounts are V3 keystores encrypted in the browser with the account password,
// the server keeps only this encrypted JSON. Stored format: [keystore[], names[], index in use].
import {
  decryptKeystoreJson,
  encryptKeystoreJson,
  formatEther,
  getAddress,
  HDNodeWallet,
  JsonRpcProvider,
  Mnemonic,
  Wallet,
} from 'ethers'
import { RPC_URL } from './config'

export interface Keystore {
  address: string
  [key: string]: unknown
}

export interface StoredWallet {
  keystores: Keystore[]
  names: string[]
  inUse: number
}

export interface Account {
  address: string
  privateKey: string
}

/** scrypt lighter than the ethers default: encrypting and decrypting several accounts stays fast even on a phone */
const SCRYPT = { N: 1 << 14, r: 8, p: 1 }

export function parseWallet(claim: unknown): StoredWallet {
  let raw: unknown = claim
  if (typeof claim === 'string') {
    try {
      raw = JSON.parse(claim)
    } catch {
      raw = null
    }
  }
  const [keystores, names, inUse] = Array.isArray(raw) ? raw : []
  const ks = Array.isArray(keystores) ? (keystores as Keystore[]) : []
  return {
    keystores: ks,
    names: ks.map((_, i) => (Array.isArray(names) && typeof names[i] === 'string' && names[i].trim()) || `Account ${i + 1}`),
    inUse: typeof inUse === 'number' && inUse >= 0 && inUse < ks.length ? inUse : 0,
  }
}

export function serializeWallet(w: StoredWallet): string {
  return JSON.stringify([w.keystores, w.names, w.inUse])
}

export function addressOf(k: Keystore): string {
  return getAddress(k.address.startsWith('0x') ? k.address : `0x${k.address}`)
}

export async function decryptAll(w: StoredWallet, password: string): Promise<Account[]> {
  return Promise.all(
    w.keystores.map(async (k) => {
      const a = await decryptKeystoreJson(JSON.stringify(k), password)
      return { address: a.address, privateKey: a.privateKey }
    }),
  )
}

/**
 * A slot of the wallet: encrypted keystore, clear-text account, or both.
 * Keystore only = locked account: encrypted with another (old) password, it stays there until the password comes back to mind.
 * Account only = to be encrypted on save.
 */
export interface Slot {
  keystore?: Keystore
  account?: Account
}

export function slotAddress(s: Slot): string {
  return s.account?.address ?? addressOf(s.keystore!)
}

/** Opens the keystores that open with this password; the others stay locked, never thrown away. */
export async function openAll(w: StoredWallet, password: string): Promise<Slot[]> {
  return Promise.all(
    w.keystores.map(async (keystore) => {
      try {
        const a = await decryptKeystoreJson(JSON.stringify(keystore), password)
        return { keystore, account: { address: a.address, privateKey: a.privateKey } }
      } catch {
        return { keystore }
      }
    }),
  )
}

/** Encrypts only the slots without a keystore; the others (locked ones included) stay as they were. */
export async function sealAll(slots: Slot[], password: string): Promise<Keystore[]> {
  return Promise.all(slots.map(async (s) => s.keystore ?? (await encryptAll([s.account!], password))[0]))
}

export async function encryptAll(accounts: Account[], password: string): Promise<Keystore[]> {
  return Promise.all(
    accounts.map(async (a) => JSON.parse(await encryptKeystoreJson({ address: a.address, privateKey: a.privateKey }, password, { scrypt: SCRYPT })) as Keystore),
  )
}

export function newAccount(): Account {
  const w = Wallet.createRandom()
  return { address: w.address, privateKey: w.privateKey }
}

export function fromPrivateKey(key: string): Account {
  const k = key.trim()
  const w = new Wallet(k.startsWith('0x') ? k : `0x${k}`)
  return { address: w.address, privateKey: w.privateKey }
}

/** Standard Ethereum BIP-44 account (m/44'/60'/0'/0/i) from the mnemonic phrase */
export function fromMnemonic(phrase: string, index = 0): Account {
  const w = HDNodeWallet.fromMnemonic(Mnemonic.fromPhrase(phrase.trim().toLowerCase().replace(/\s+/g, ' ')), `m/44'/60'/0'/0/${index}`)
  return { address: w.address, privateKey: w.privateKey }
}

let provider: JsonRpcProvider | undefined

export async function balanceOf(address: string): Promise<string> {
  provider ??= new JsonRpcProvider(RPC_URL, undefined, { staticNetwork: true })
  return formatEther(await provider.getBalance(address))
}
