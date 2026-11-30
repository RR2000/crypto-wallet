// OpenID Connect login with the authorization server (Authorization Code + PKCE, public client)
// and calls to the wallet API with the access token.
import { UserManager, type User } from 'oidc-client-ts'
import { reactive } from 'vue'
import { AUTH_URL, CLIENT_ID } from './config'
import { parseWallet, serializeWallet, type StoredWallet } from './wallet'
import type { Envelope, UnlockKey } from './unlock'

const manager = new UserManager({
  authority: AUTH_URL,
  client_id: CLIENT_ID,
  redirect_uri: `${window.location.origin}/callback`,
  post_logout_redirect_uri: `${window.location.origin}/`,
  response_type: 'code',
  scope: 'openid profile email wallet',
  loadUserInfo: true,
  automaticSilentRenew: false,
})

export interface Profile {
  email: string
  firstName: string
  lastName: string
  /** false for an account that came from GitHub or the single login and has not chosen its wallet passphrase yet */
  hasPassword: boolean
  /** how the user signed in: password, github, zitadel (single login) or demo; github and zitadel may choose a new passphrase without the old one */
  login: string
}

/** The passphrase of a demo sandbox, given once by the server: kept for this tab only, shown in the demo banner. */
const DEMO_KEY = 'wallet-demo-passphrase'

export function demoPassphrase(): string {
  try {
    return sessionStorage.getItem(DEMO_KEY) ?? ''
  } catch {
    return ''
  }
}

function forgetDemo(): void {
  try {
    sessionStorage.removeItem(DEMO_KEY)
  } catch {
    // storage not available: nothing to forget
  }
}

export const session = reactive({
  ready: false,
  profile: null as Profile | null,
  wallet: parseWallet(null) as StoredWallet,
  /** addresses the last password used does not open: encrypted with an old password */
  locked: [] as string[],
  /** the next passphrase that the server accepts is remembered on this device ("Remember on this device") */
  rememberNext: false,
  /** the next passphrase was filled in by this device: if the server rejects it, it was changed elsewhere */
  fromDevice: false,
})

let user: User | null = null

function apply(claims: Record<string, unknown>): void {
  session.profile = {
    email: String(claims.email ?? claims.sub ?? ''),
    firstName: String(claims.given_name ?? ''),
    lastName: String(claims.family_name ?? ''),
    hasPassword: claims.has_password !== false,
    // it is a token claim: userinfo does not repeat it
    login: String(user?.profile.login ?? claims.login ?? ''),
  }
  session.wallet = parseWallet(claims.wallet)
}

/** At startup: resumes the session if there is a token that is still valid. */
export async function restore(): Promise<void> {
  try {
    user = await manager.getUser()
    if (user && !user.expired) await refresh()
    else user = null
  } catch {
    user = null
  }
  session.ready = true
}

export async function login(): Promise<void> {
  await manager.signinRedirect()
}

export async function completeLogin(): Promise<void> {
  user = await manager.signinRedirectCallback()
  apply(user.profile)
}

export async function logout(): Promise<void> {
  session.profile = null
  forgetDemo()
  try {
    await manager.signoutRedirect()
  } catch {
    await manager.removeUser()
    window.location.href = '/'
  }
}

async function call(path: string, init: RequestInit = {}): Promise<Response> {
  if (!user || user.expired) {
    await login()
    throw new Error('Session expired: log in again.')
  }
  return fetch(`${AUTH_URL}${path}`, {
    ...init,
    headers: { ...(init.headers ?? {}), Authorization: `Bearer ${user.access_token}` },
  })
}

function form(data: Record<string, string>): RequestInit {
  return { method: 'POST', body: new URLSearchParams(data) }
}

/** Reads the profile and the wallet again from the server (userinfo), after every change. */
export async function refresh(): Promise<void> {
  const r = await call('/userinfo')
  if (!r.ok) throw new Error(`userinfo: ${r.status}`)
  apply(await r.json())
}

export async function verifyPassword(password: string): Promise<boolean> {
  const r = await call('/api/password/verify', form({ password }))
  return r.status === 204
}

export async function saveWallet(w: StoredWallet): Promise<void> {
  const r = await call('/api/wallet', form({ wallet: serializeWallet(w) }))
  if (!r.ok) throw new Error(`saving the wallet failed (${r.status})`)
  await refresh()
}

export async function changePassword(currentPassword: string, newPassword: string): Promise<boolean> {
  const r = await call('/api/password', form({ currentPassword, newPassword }))
  return r.status === 204
}

export async function setPassword(newPassword: string): Promise<boolean> {
  const r = await call('/api/password/set', form({ newPassword }))
  return r.status === 204
}

export interface Features {
  /** email + password sign-in and registration (off with the single login only) */
  password: boolean
  github: boolean
  /** forgotten password by email (link on the login page) */
  passwordReset: boolean
  /** "Continue with raoulrondinella.dev", the single login */
  zitadel: boolean
  /** "Try the demo" */
  demo: boolean
}

/** What the server offers. */
export async function features(): Promise<Features> {
  try {
    const r = await fetch(`${AUTH_URL}/features`)
    if (r.ok) return { password: true, zitadel: false, demo: false, ...(await r.json()) }
  } catch {
    // server not reachable: nothing is offered
  }
  return { password: false, github: false, passwordReset: false, zitadel: false, demo: false }
}

/**
 * "Try the demo": the server opens a sandbox and signs this browser in to it, then the usual login (code + PKCE)
 * goes through without asking anything. Returns an error text, or never returns (the browser leaves for the login).
 */
export async function startDemo(): Promise<string> {
  let r: Response
  try {
    r = await fetch(`${AUTH_URL}/demo`, { method: 'POST' })
  } catch {
    return 'The server cannot be reached: try again in a moment.'
  }
  if (r.status === 404) return 'The demo is not available here.'
  const body = (await r.json().catch(() => ({}))) as { passphrase?: string; error?: string }
  if (r.status === 429) {
    return body.error === 'DEMO_FULL'
      ? 'Too many demos are open right now: try again later.'
      : 'You opened several demos in the last hour: try again later.'
  }
  if (!r.ok || !body.passphrase) return `The demo did not start (${r.status}).`
  try {
    sessionStorage.setItem(DEMO_KEY, body.passphrase)
  } catch {
    // no storage: the passphrase is lost with the page, the demo still works for viewing
  }
  await manager.removeUser()
  await login()
  return ''
}

/** The passkeys that unlock the wallet (opaque envelopes of the passphrase, see unlock.ts). */
export async function listUnlockKeys(): Promise<UnlockKey[]> {
  const r = await call('/api/unlock-keys')
  if (!r.ok) throw new Error(`passkeys: ${r.status}`)
  return r.json()
}

export async function addUnlockKey(k: { label: string; credentialId: string; prfSalt: string } & Envelope): Promise<void> {
  const r = await call('/api/unlock-keys', form({ label: k.label, credentialId: k.credentialId, prfSalt: k.prfSalt, iv: k.iv, ciphertext: k.ciphertext }))
  if (r.status === 409) throw new Error('This wallet already has 10 passkeys: remove one first.')
  if (!r.ok) throw new Error(`saving the passkey failed (${r.status})`)
}

export async function removeUnlockKey(id: string): Promise<void> {
  const r = await call(`/api/unlock-keys/${encodeURIComponent(id)}`, { method: 'DELETE' })
  if (!r.ok && r.status !== 404) throw new Error(`removing the passkey failed (${r.status})`)
}

export async function resetPassword(newPassword: string): Promise<boolean> {
  const r = await call('/api/password/reset', form({ newPassword }))
  return r.status === 204
}
