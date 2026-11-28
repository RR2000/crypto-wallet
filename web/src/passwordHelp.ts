// What to say when the account password is rejected. Whoever signed in with GitHub can choose a new one
// without the old one (Account page, "Forgot password" card): it is offered right away instead of leaving them stuck.

/** Where the "Forgot password" link leads: the card on the Account page. */
export const FORGOT_PASSWORD_LINK = '/account#password-dimenticata'

/** true if the account has a password and a new one can be chosen without the old one (GitHub login). */
export function canResetWithoutOld(profile: { hasPassword: boolean; login: string } | null | undefined): boolean {
  return !!profile && profile.hasPassword && profile.login === 'github'
}

/** Password rejected; `offerReset` says whether to offer the forgotten-password route. */
export class WrongPasswordError extends Error {
  constructor(readonly offerReset: boolean) {
    super(offerReset
      ? 'The password does not match the account\'s. If you do not remember it: you signed in with GitHub, so you can '
        + 'choose a new one in Account, under "Forgot password". The accounts you have stay in the wallet '
        + 'and unlock with the old password, should it come back to you.'
      : 'The password does not match the account\'s.')
    this.name = 'WrongPasswordError'
  }
}

/** true if the error is a rejected password for which the "Forgot password" button is worth showing. */
export function offersReset(e: unknown): boolean {
  return e instanceof WrongPasswordError && e.offerReset
}
