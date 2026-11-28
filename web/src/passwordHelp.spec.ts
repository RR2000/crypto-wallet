import { describe, expect, it } from 'vitest'
import { canResetWithoutOld, FORGOT_PASSWORD_LINK, offersReset, WrongPasswordError } from './passwordHelp'

describe('rejected password', () => {
  it('offers the forgotten password only to whoever signed in with GitHub and already has a password', () => {
    expect(canResetWithoutOld({ hasPassword: true, login: 'github' })).toBe(true)
    expect(canResetWithoutOld({ hasPassword: true, login: 'password' })).toBe(false)
    expect(canResetWithoutOld({ hasPassword: true, login: '' })).toBe(false)
    // without a password there is nothing to forget: they choose one first
    expect(canResetWithoutOld({ hasPassword: false, login: 'github' })).toBe(false)
    expect(canResetWithoutOld(null)).toBe(false)
    expect(canResetWithoutOld(undefined)).toBe(false)
  })

  it('with GitHub the message shows the way and says the keys stay', () => {
    const e = new WrongPasswordError(true)
    expect(e.message).toMatch(/^The password does not match the account's\./)
    expect(e.message).toContain('"Forgot password"')
    expect(e.message).toContain('stay in the wallet')
    expect(e.message).toContain('old password')
    expect(offersReset(e)).toBe(true)
  })

  it('without GitHub the plain message stays, with no button', () => {
    const e = new WrongPasswordError(false)
    expect(e.message).toBe('The password does not match the account\'s.')
    expect(e).toBeInstanceOf(Error)
    expect(offersReset(e)).toBe(false)
    expect(offersReset(new Error('other'))).toBe(false)
    expect(offersReset('string')).toBe(false)
  })

  it('the link leads to the card on the Account page', () => {
    expect(FORGOT_PASSWORD_LINK).toBe('/account#password-dimenticata')
  })
})
