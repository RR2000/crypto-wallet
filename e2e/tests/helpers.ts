import { expect, test, type CDPSession, type Locator, type Page } from '@playwright/test'

/** Only the app itself: anything else (the Sepolia node for the balances, fonts...) is aborted. */
export async function onlyTheApp(page: Page): Promise<void> {
  const app = new URL(String(test.info().project.use.baseURL)).host
  await page.context().route('**/*', (route) =>
    new URL(route.request().url()).host === app ? route.continue() : route.abort('blockedbyclient'))
}

/** A virtual platform authenticator (like Touch ID or Windows Hello), with or without the PRF extension. */
export async function virtualAuthenticator(page: Page, hasPrf: boolean): Promise<{ cdp: CDPSession; id: string }> {
  const cdp = await page.context().newCDPSession(page)
  await cdp.send('WebAuthn.enable', { enableUI: false })
  const { authenticatorId } = await cdp.send('WebAuthn.addVirtualAuthenticator', {
    options: {
      protocol: 'ctap2',
      ctap2Version: 'ctap2_1',
      transport: 'internal',
      hasResidentKey: true,
      hasUserVerification: true,
      isUserVerified: true,
      automaticPresenceSimulation: true,
      hasPrf,
    },
  })
  return { cdp, id: authenticatorId }
}

export async function passkeysOnDevice(a: { cdp: CDPSession; id: string }): Promise<number> {
  const { credentials } = await a.cdp.send('WebAuthn.getCredentials', { authenticatorId: a.id })
  return credentials.length
}

let counter = 0
export function newEmail(tag: string): string {
  return `e2e-${tag}-${Date.now()}-${counter++}@example.com`
}

/** Registers an account with email and password (that is also the wallet passphrase) and signs in to the web app. */
export async function signUpAndIn(page: Page, email: string, passphrase: string): Promise<void> {
  await page.goto('/auth/newUser')
  await page.locator('#email').fill(email)
  await page.locator('#password').fill(passphrase)
  await page.locator('#firstName').fill('Ada')
  await page.locator('#lastName').fill('Tester')
  await page.getByRole('button', { name: 'Create account' }).click()
  await expect(page).toHaveURL(/\/auth\/login\?registered/)

  await page.goto('/wallet')
  await page.getByRole('button', { name: 'Log in', exact: true }).first().click()
  await expect(page).toHaveURL(/\/auth\/login/)
  await page.locator('#username').fill(email)
  await page.locator('#password').fill(passphrase)
  await page.getByRole('button', { name: 'Sign in' }).click()

  // first sign-in: the consent page of the authorization server, every scope (the wallet one included)
  const consent = page.locator('#submit-consent')
  const wallet = page.getByRole('heading', { name: 'My wallet' })
  await expect(consent.or(wallet)).toBeVisible()
  if (await consent.isVisible()) {
    for (const box of await page.locator('input[type=checkbox][name=scope]').all()) await box.check()
    await consent.click()
  }
  await expect(wallet).toBeVisible()
}

/** The open dialog with this title (Vuetify overlay). */
export function dialog(page: Page, title: string): Locator {
  return page.locator('.v-overlay--active .v-card').filter({ hasText: title })
}

export function passphraseField(scope: Locator): Locator {
  return scope.locator('input[autocomplete="current-password"]')
}

export async function newAccount(page: Page, passphrase: string): Promise<void> {
  await page.getByRole('button', { name: 'New account' }).click()
  const ask = dialog(page, 'New account')
  await passphraseField(ask).fill(passphrase)
  await ask.getByRole('button', { name: 'Confirm' }).click()
  await expect(page.getByText('Account created.')).toBeVisible()
}

/** Clicks "Show private key" on the first account; returns the dialog that asks how to unlock. */
export async function askToShowKey(page: Page): Promise<Locator> {
  await page.getByRole('button', { name: 'Show private key' }).first().click()
  const ask = dialog(page, 'Show the private key?')
  await expect(ask).toBeVisible()
  return ask
}

/** The private key is on screen (the wallet was unlocked); closes it. */
export async function expectKeyShown(page: Page): Promise<void> {
  const key = page.locator('.v-overlay--active .v-card-text.mono')
  await expect(key).toHaveText(/^\s*0x[0-9a-f]{64}\s*$/)
  await page.locator('.v-overlay--active').getByRole('button', { name: 'Close' }).click()
  await expect(key).toHaveCount(0)
}

export function unlockCard(page: Page): Locator {
  return page.locator('.v-card').filter({ hasText: 'Unlock without typing the passphrase' })
}

export async function openAccount(page: Page): Promise<void> {
  await page.goto('/account')
  await expect(unlockCard(page)).toBeVisible()
}

/** What the server keeps for this account, read the way the page reads it. */
export async function serverUnlockKeys(page: Page): Promise<Array<Record<string, string>>> {
  const listed = page.waitForResponse((r) => r.url().endsWith('/auth/api/unlock-keys') && r.request().method() === 'GET')
  await openAccount(page)
  const r = await listed
  expect(r.status()).toBe(200)
  return r.json()
}

export async function addPasskey(page: Page, passphrase: string, label: string): Promise<void> {
  await openAccount(page)
  const card = unlockCard(page)
  await card.getByLabel('Name of the passkey (optional)').fill(label)
  await card.locator('input[type=password]').fill(passphrase)
  await card.getByRole('button', { name: 'Add a passkey to unlock' }).click()
}
