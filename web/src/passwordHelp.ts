// What to say when the wallet passphrase is rejected. Whoever signed in with GitHub or the single login can choose a
// new one without the old one (Account page, "Forgot passphrase" card): it is offered right away instead of leaving
// them stuck.

/** Where the "Forgot password" link leads: the card on the Account page. */
export const FORGOT_PASSWORD_LINK = '/account#password-dimenticata'

/** The logins that proved who the user is elsewhere: GitHub and the single login of raoulrondinella.dev. */
export const LOGINS_WITH_PROOF = ['github', 'zitadel']

/** true if the account has a passphrase and a new one can be chosen without the old one (GitHub or single login). */
export function canResetWithoutOld(profile: { hasPassword: boolean; login: string } | null | undefined): boolean {
  return !!profile && profile.hasPassword && LOGINS_WITH_PROOF.includes(profile.login)
}

/** Password rejected; `offerReset` says whether to offer the forgotten-password route. */
export class WrongPasswordError extends Error {
  constructor(readonly offerReset: boolean) {
    super(offerReset
      ? 'The passphrase does not match the wallet\'s. If you do not remember it, you can choose a new one in Account, '
        + 'under "Forgot passphrase". The accounts you have stay in the wallet and unlock with the old passphrase, '
        + 'should it come back to you.'
      : 'The passphrase does not match the wallet\'s.')
    this.name = 'WrongPasswordError'
  }
}

/** true if the error is a rejected password for which the "Forgot password" button is worth showing. */
export function offersReset(e: unknown): boolean {
  return e instanceof WrongPasswordError && e.offerReset
}
