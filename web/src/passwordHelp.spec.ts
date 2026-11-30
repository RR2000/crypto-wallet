import { describe, expect, it } from 'vitest'
import { canResetWithoutOld, FORGOT_PASSWORD_LINK, offersReset, WrongPasswordError } from './passwordHelp'

describe('rejected passphrase', () => {
  it('offers the forgotten passphrase only after GitHub or the single login, to whoever already has one', () => {
    expect(canResetWithoutOld({ hasPassword: true, login: 'github' })).toBe(true)
    expect(canResetWithoutOld({ hasPassword: true, login: 'zitadel' })).toBe(true)
    expect(canResetWithoutOld({ hasPassword: true, login: 'password' })).toBe(false)
    // a demo sandbox has its passphrase filled in, nothing to forget
    expect(canResetWithoutOld({ hasPassword: true, login: 'demo' })).toBe(false)
    expect(canResetWithoutOld({ hasPassword: true, login: '' })).toBe(false)
    // without a passphrase there is nothing to forget: they choose one first
    expect(canResetWithoutOld({ hasPassword: false, login: 'github' })).toBe(false)
    expect(canResetWithoutOld({ hasPassword: false, login: 'zitadel' })).toBe(false)
    expect(canResetWithoutOld(null)).toBe(false)
    expect(canResetWithoutOld(undefined)).toBe(false)
  })

  it('after GitHub or the single login the message shows the way and says the keys stay', () => {
    const e = new WrongPasswordError(true)
    expect(e.message).toMatch(/^The passphrase does not match the wallet's\./)
    expect(e.message).toContain('"Forgot passphrase"')
    expect(e.message).toContain('stay in the wallet')
    expect(e.message).toContain('old passphrase')
    expect(offersReset(e)).toBe(true)
  })

  it('otherwise the plain message stays, with no button', () => {
    const e = new WrongPasswordError(false)
    expect(e.message).toBe('The passphrase does not match the wallet\'s.')
    expect(e).toBeInstanceOf(Error)
    expect(offersReset(e)).toBe(false)
    expect(offersReset(new Error('other'))).toBe(false)
    expect(offersReset('string')).toBe(false)
  })

  it('the link leads to the card on the Account page', () => {
    expect(FORGOT_PASSWORD_LINK).toBe('/account#password-dimenticata')
  })
})
