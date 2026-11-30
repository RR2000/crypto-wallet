// End-to-end tests of the passkey unlock, in Chromium with its virtual WebAuthn authenticator (CDP), against the app
// started by compose in CI (see .github/workflows/ci.yml, job e2e). Every request that leaves the app is aborted:
// the tests never reach a blockchain node or any other site.
import { defineConfig, devices } from '@playwright/test'

// a *.localhost name: a secure context like localhost, and a valid WebAuthn relying party (an IP address is not);
// "localhost" itself is refused as a redirect URI by the authorization server (RFC 8252)
const WALLET_HOST = 'wallet.localhost'

export default defineConfig({
  testDir: 'tests',
  timeout: 120_000,
  expect: { timeout: 30_000 },
  workers: 1,
  forbidOnly: true,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    ...devices['Desktop Chrome'],
    // the full Chromium in its new headless mode, with the whole WebAuthn stack
    channel: 'chromium',
    baseURL: process.env.WALLET_URL ?? `http://${WALLET_HOST}:8082`,
    launchOptions: { args: [`--host-resolver-rules=MAP ${WALLET_HOST} 127.0.0.1`] },
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
})
