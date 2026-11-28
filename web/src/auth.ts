// OpenID Connect login with the authorization server (Authorization Code + PKCE, public client)
// and calls to the wallet API with the access token.
import { UserManager, type User } from 'oidc-client-ts'
import { reactive } from 'vue'
import { AUTH_URL, CLIENT_ID } from './config'
import { parseWallet, serializeWallet, type StoredWallet } from './wallet'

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
  /** false for an account that came from GitHub and has not chosen its password yet (the one that encrypts the wallet) */
  hasPassword: boolean
  /** how the user signed in: "github" allows choosing a new password without the old one */
  login: string
}

export const session = reactive({
  ready: false,
  profile: null as Profile | null,
  wallet: parseWallet(null) as StoredWallet,
  /** addresses the last password used does not open: encrypted with an old password */
  locked: [] as string[],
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

/** What the server offers: "Sign in with GitHub" and the forgotten password by email (link on the login page). */
export async function features(): Promise<{ github: boolean; passwordReset: boolean }> {
  try {
    const r = await fetch(`${AUTH_URL}/features`)
    if (r.ok) return await r.json()
  } catch {
    // server not reachable: nothing is offered
  }
  return { github: false, passwordReset: false }
}

export async function resetPassword(newPassword: string): Promise<boolean> {
  const r = await call('/api/password/reset', form({ newPassword }))
  return r.status === 204
}
