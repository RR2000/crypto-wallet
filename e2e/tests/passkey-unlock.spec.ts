// The passkey unlock end to end: a passkey (virtual authenticator of Chromium, with PRF) keeps the wallet passphrase
// encrypted and the server stores only opaque data; "remember on this device"; a new passphrase removes both; the demo
// needs no passphrase at all.
import { expect, test } from '@playwright/test'
import {
  addPasskey,
  askToShowKey,
  dialog,
  expectKeyShown,
  newAccount,
  newEmail,
  onlyTheApp,
  openAccount,
  passkeysOnDevice,
  passphraseField,
  serverUnlockKeys,
  signUpAndIn,
  unlockCard,
  virtualAuthenticator,
} from './helpers'

const PASSPHRASE = 'correct horse battery staple'

test.beforeEach(async ({ page }) => {
  await onlyTheApp(page)
})

test('a passkey unlocks the wallet without the passphrase, and the server never sees it', async ({ page }) => {
  const authenticator = await virtualAuthenticator(page, true)
  await signUpAndIn(page, newEmail('passkey'), PASSPHRASE)
  await newAccount(page, PASSPHRASE)

  const sent: string[] = []
  page.on('request', (r) => {
    if (r.url().includes('/auth/api/unlock-keys') && r.method() === 'POST') sent.push(r.postData() ?? '')
  })
  await addPasskey(page, PASSPHRASE, 'CI authenticator')
  const card = unlockCard(page)
  await expect(card.getByText('Passkey added')).toBeVisible()
  await expect(card.getByText('CI authenticator')).toBeVisible()
  expect(await passkeysOnDevice(authenticator)).toBe(1)

  // what went to the server: opaque base64url, never the passphrase
  expect(sent).toHaveLength(1)
  expect(sent[0]).not.toContain('correct')
  const stored = await serverUnlockKeys(page)
  expect(stored).toHaveLength(1)
  expect(Object.keys(stored[0]).sort()).toEqual(['ciphertext', 'createdAt', 'credentialId', 'id', 'iv', 'label', 'prfSalt'])
  expect(JSON.stringify(stored)).not.toContain('correct')

  // unlock with the passkey, no passphrase typed
  await page.goto('/wallet')
  const ask = await askToShowKey(page)
  await expect(passphraseField(ask)).toHaveValue('')
  await ask.getByRole('button', { name: 'Unlock with a passkey' }).click()
  await expectKeyShown(page)

  // the passphrase still works: it is the way back
  const again = await askToShowKey(page)
  await passphraseField(again).fill(PASSPHRASE)
  await again.getByRole('button', { name: 'Confirm' }).click()
  await expectKeyShown(page)

  // removed from the account: gone on the server too
  await openAccount(page)
  await card.getByRole('button', { name: 'Remove' }).click()
  await expect(card.getByText('"CI authenticator" removed')).toBeVisible()
  expect(await serverUnlockKeys(page)).toEqual([])
})

test('without PRF a clear message, and nothing is saved', async ({ page }) => {
  await virtualAuthenticator(page, false)
  await signUpAndIn(page, newEmail('noprf'), PASSPHRASE)
  await addPasskey(page, PASSPHRASE, 'Old key')
  const card = unlockCard(page)
  await expect(card.getByText(/does not support the PRF extension/)).toBeVisible()
  await expect(card.getByText(/Nothing was saved here/)).toBeVisible()
  expect(await serverUnlockKeys(page)).toEqual([])
})

test('remember on this device fills the passphrase in, forget this device takes it away', async ({ page }) => {
  await signUpAndIn(page, newEmail('remember'), PASSPHRASE)
  await newAccount(page, PASSPHRASE)

  // off by default; ticked once, with the passphrase typed
  const ask = await askToShowKey(page)
  const remember = ask.getByLabel('Remember on this device for 30 days')
  await expect(remember).not.toBeChecked()
  await passphraseField(ask).fill(PASSPHRASE)
  await remember.check()
  await expect(ask.getByText('Only this browser on this device keeps it')).toBeVisible()
  await ask.getByRole('button', { name: 'Confirm' }).click()
  await expectKeyShown(page)

  // a new page load: the device fills it in, nothing to type
  await page.reload()
  const filled = await askToShowKey(page)
  await expect(filled.getByText('Filled in by this device')).toBeVisible()
  await expect(passphraseField(filled)).not.toHaveValue('')
  await filled.getByRole('button', { name: 'Confirm' }).click()
  await expectKeyShown(page)

  // the key kept in IndexedDB cannot be exported
  const extractable = await page.evaluate(() => new Promise<boolean[]>((resolve, reject) => {
    const req = indexedDB.open('crypto-wallet', 1)
    req.onerror = () => reject(req.error)
    req.onsuccess = () => {
      const all = req.result.transaction('remember').objectStore('remember').getAll()
      all.onsuccess = () => resolve(all.result.map((e: { key: CryptoKey }) => e.key.extractable))
      all.onerror = () => reject(all.error)
    }
  }))
  expect(extractable).toEqual([false])

  await openAccount(page)
  const card = unlockCard(page)
  await expect(card.getByText('This browser remembers the passphrase until')).toBeVisible()
  await card.getByRole('button', { name: 'Forget this device' }).click()
  await expect(card.getByText('This device does not remember the passphrase any more.')).toBeVisible()

  await page.goto('/wallet')
  const empty = await askToShowKey(page)
  await expect(empty.getByText('Filled in by this device')).toHaveCount(0)
  await expect(passphraseField(empty)).toHaveValue('')
})

test('a new passphrase removes the passkeys on the server and what the device remembers', async ({ page }) => {
  const NEW = 'a brand new passphrase'
  await virtualAuthenticator(page, true)
  await signUpAndIn(page, newEmail('change'), PASSPHRASE)
  await newAccount(page, PASSPHRASE)
  await addPasskey(page, PASSPHRASE, 'CI authenticator')
  await expect(unlockCard(page).getByText('Passkey added')).toBeVisible()

  await page.goto('/wallet')
  const ask = await askToShowKey(page)
  await passphraseField(ask).fill(PASSPHRASE)
  await ask.getByLabel('Remember on this device for 30 days').check()
  await ask.getByRole('button', { name: 'Confirm' }).click()
  await expectKeyShown(page)

  await openAccount(page)
  await expect(unlockCard(page).getByText('This browser remembers the passphrase until')).toBeVisible()
  const change = page.locator('.v-card').filter({ hasText: 'Change the wallet passphrase' })
  const fields = change.locator('input[type=password]')
  await fields.nth(0).fill(PASSPHRASE)
  await fields.nth(1).fill(NEW)
  await fields.nth(2).fill(NEW)
  await change.getByRole('button', { name: 'Change the passphrase' }).click()
  await expect(page.getByText(/Passphrase changed/)).toBeVisible()
  await expect(page.getByText(/add them again below/)).toBeVisible()

  // gone on the server and on this device
  expect(await serverUnlockKeys(page)).toEqual([])
  await expect(unlockCard(page).getByText('This device does not remember the passphrase.')).toBeVisible()

  // the dialog offers neither the passkey nor a filled-in passphrase; the new passphrase opens the wallet
  await page.goto('/wallet')
  const after = await askToShowKey(page)
  await expect(passphraseField(after)).toHaveValue('')
  await expect(after.getByRole('button', { name: 'Unlock with a passkey' })).toHaveCount(0)
  await passphraseField(after).fill(NEW)
  await after.getByRole('button', { name: 'Confirm' }).click()
  await expectKeyShown(page)
})

test('the demo works without any passphrase dialog', async ({ page }) => {
  await page.goto('/demo')
  await expect(page.getByRole('heading', { name: 'My wallet' })).toBeVisible()
  const banner = page.locator('.demo-banner')
  await expect(banner).toContainText('Demo sandbox')
  await expect(banner.locator('code')).toHaveCount(0)

  // the first account is there; a second one, then its key, without being asked anything
  await expect(page.getByRole('button', { name: 'Show private key' })).toHaveCount(1)
  await page.getByRole('button', { name: 'New account' }).click()
  await expect(page.getByText('Account created.')).toBeVisible()
  await page.getByRole('button', { name: 'Show private key' }).nth(1).click()
  await expectKeyShown(page)
  // the passphrase dialog was never even rendered
  await expect(passphraseField(page.locator('body'))).toHaveCount(0)
  await expect(dialog(page, 'New account')).toHaveCount(0)

  await page.goto('/account')
  await expect(page.getByText('In the demo the passphrase is handled for you')).toBeVisible()
})
