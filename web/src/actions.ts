// Wallet operations that touch the keys: the wallet passphrase is checked on the server, the wallet is decrypted in
// the browser, changed, encrypted again and saved. Private keys never leave the browser in clear text; the passphrase
// goes to the server only to be checked (over HTTPS, as in an ordinary login). For the accounts that sign in with
// email and password the passphrase is that same password, as it always was; with the single login of
// raoulrondinella.dev it is only the key of the wallet.
// An account encrypted with another passphrase (after a "forgot") stays locked but is never lost.
import { changePassword, refresh, resetPassword, saveWallet, session, setPassword, verifyPassword } from './auth'
import { openAll, sealAll, slotAddress, type Slot } from './wallet'
import { canResetWithoutOld, WrongPasswordError } from './passwordHelp'
import { decryptKeystoreJson } from 'ethers'
import { forgetDevice, rememberOnDevice } from './unlock'

export async function unlock(password: string): Promise<Slot[]> {
  if (!session.profile?.hasPassword) throw new Error('First choose a wallet passphrase on the Account page: it protects the keys.')
  const account = session.profile.email
  const fromDevice = session.fromDevice
  session.fromDevice = false
  if (!(await verifyPassword(password))) {
    // what this device remembered is old (changed elsewhere): away
    session.rememberNext = false
    await forgetDevice(account)
    if (fromDevice) {
      throw new Error('The passphrase this device remembered no longer opens the wallet: it was changed on another '
        + 'device. This device forgot it: type the new passphrase (and tick "Remember" again if you like).')
    }
    throw new WrongPasswordError(canResetWithoutOld(session.profile))
  }
  if (session.rememberNext) {
    session.rememberNext = false
    await rememberOnDevice(account, password).catch(() => undefined)
  }
  const slots = await openAll(session.wallet, password)
  session.locked = slots.filter((s) => !s.account).map(slotAddress)
  return slots
}

export async function editAccounts(password: string, edit: (slots: Slot[], names: string[]) => void): Promise<void> {
  const slots = await unlock(password)
  const names = [...session.wallet.names]
  edit(slots, names)
  const keystores = await sealAll(slots, password)
  const inUse = Math.min(session.wallet.inUse, Math.max(keystores.length - 1, 0))
  await saveWallet({ keystores, names, inUse })
  session.locked = slots.filter((s) => !s.account).map(slotAddress)
}

export async function renameAndSelect(names: string[], inUse: number): Promise<void> {
  await saveWallet({ ...session.wallet, names, inUse })
}

/** Changes the password and encrypts the accounts that open again with the new one (locked ones stay as they are). */
export async function changeAccountPassword(currentPassword: string, newPassword: string): Promise<void> {
  const slots = await unlock(currentPassword)
  const keystores = await sealAll(slots.map((s) => (s.account ? { account: s.account } : s)), newPassword)
  if (!(await changePassword(currentPassword, newPassword))) throw new Error('Wrong current passphrase.')
  await saveWallet({ ...session.wallet, keystores })
  // the server removed the passkeys (they hold the old passphrase); this device forgets it too
  await forgetDevice(session.profile?.email ?? '')
}

/** First passphrase of an account that came from GitHub or the single login. */
export async function chooseFirstPassword(password: string): Promise<void> {
  if (!(await setPassword(password))) throw new Error('The account already has a passphrase.')
  await refresh()
}

/** Forgotten passphrase, after a GitHub or single login: a new passphrase, the wallet is not touched. */
export async function resetForgottenPassword(password: string): Promise<void> {
  if (!(await resetPassword(password))) throw new Error('To choose a new passphrase without the old one, log out and sign in again with raoulrondinella.dev or GitHub.')
  await forgetDevice(session.profile?.email ?? '')
  await refresh()
  session.locked = session.wallet.keystores.map((k) => slotAddress({ keystore: k }))
}

/** Opens the locked accounts with an old password and encrypts them with the current one. */
export async function recoverLocked(oldPassword: string, currentPassword: string): Promise<number> {
  const slots = await unlock(currentPassword)
  let recovered = 0
  for (const s of slots) {
    if (s.account) continue
    try {
      const a = await decryptKeystoreJson(JSON.stringify(s.keystore), oldPassword)
      s.account = { address: a.address, privateKey: a.privateKey }
      s.keystore = undefined
      recovered++
    } catch {
      // this is not its password: it stays locked
    }
  }
  if (recovered === 0) throw new Error('No locked account opens with this passphrase.')
  await saveWallet({ ...session.wallet, keystores: await sealAll(slots, currentPassword) })
  session.locked = slots.filter((s) => !s.account).map(slotAddress)
  return recovered
}
