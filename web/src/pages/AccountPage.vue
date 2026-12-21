<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { features, login, logout, session } from '../auth'
import { changeAccountPassword, chooseFirstPassword, recoverLocked, resetForgottenPassword } from '../actions'
import { FORGOT_PASSWORD_LINK, LOGINS_WITH_PROOF, offersReset } from '../passwordHelp'
import UnlockCard from '../components/UnlockCard.vue'

const MIN = 8
const visible = ref(false)
const busy = ref(false)
const error = ref('')
const forgotOffer = ref(false)
const done = ref('')
// one form per card: the fields do not mix
type Fields = { current: string; next: string; confirm: string; old: string }
const empty = (): Fields => ({ current: '', next: '', confirm: '', old: '' })
const first = reactive(empty())
const changing = reactive(empty())
const forgot = reactive(empty())
const old = reactive(empty())

// signed in with GitHub or the single login: a new passphrase without the old one is allowed
const withProof = computed(() => LOGINS_WITH_PROOF.includes(session.profile?.login ?? ''))
const signedInWith = computed(() => ({ github: 'GitHub', zitadel: 'raoulrondinella.dev', demo: 'the demo' } as Record<string, string>)[session.profile?.login ?? ''] ?? '')
const isDemo = computed(() => session.profile?.login === 'demo')
// forgotten password by email: only if the server can send mail; the single login: only if the server offers it
const byEmail = ref(false)
const zitadel = ref(false)
onMounted(async () => {
  const f = await features()
  byEmail.value = f.passwordReset
  zitadel.value = f.zitadel
})
const type = computed(() => (visible.value ? 'text' : 'password'))

async function run(f: Fields, job: () => Promise<string>, checkNew = true): Promise<void> {
  error.value = ''
  forgotOffer.value = false
  done.value = ''
  if (checkNew && f.next.length < MIN) return void (error.value = `The new passphrase must be at least ${MIN} characters long.`)
  if (checkNew && f.next !== f.confirm) return void (error.value = 'The two new passphrases do not match.')
  busy.value = true
  try {
    done.value = await job()
    Object.assign(f, empty())
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
    forgotOffer.value = offersReset(e)
  } finally {
    busy.value = false
  }
}

// a new passphrase removes the passkeys and what this device remembers: the card reads them again
const unlockCard = ref(0)
const AGAIN = ' Passkeys and remembered devices held the old passphrase, so they were removed: add them again below if you used them.'

const choose = () => run(first, async () => { await chooseFirstPassword(first.next); return 'Passphrase chosen: you can now create and import accounts.' })
const change = () => run(changing, async () => {
  await changeAccountPassword(changing.current, changing.next)
  unlockCard.value++
  return 'Passphrase changed: the wallet is now encrypted with the new one.' + AGAIN
})
const reset = () => run(forgot, async () => {
  await resetForgottenPassword(forgot.next)
  unlockCard.value++
  return (session.wallet.keystores.length
    ? 'New passphrase set. The earlier accounts stay in the wallet, locked: open them again below with the old passphrase.'
    : 'New passphrase set.') + AGAIN
})
const recover = () => run(old, async () => {
  const n = await recoverLocked(old.old, old.current)
  return n === 1 ? 'One account unlocked.' : `${n} accounts unlocked.`
}, false)
</script>

<template>
  <div v-if="!session.ready" class="text-center py-16"><VProgressCircular indeterminate color="primary" /></div>

  <VCard v-else-if="!session.profile" title="Account" class="mx-auto" max-width="32rem">
    <VCardText>Log in to see your account.</VCardText>
    <VCardActions><VBtn color="primary" variant="flat" @click="login">Log in</VBtn></VCardActions>
  </VCard>

  <VRow v-else>
    <VCol cols="12" md="5">
      <VCard title="Profile" prepend-icon="mdi-account-outline">
        <VCardText>
          <VTextField :model-value="session.profile.firstName" label="First name" readonly />
          <VTextField :model-value="session.profile.lastName" label="Last name" readonly />
          <VTextField :model-value="session.profile.email" label="Email" readonly />
          <p v-if="signedInWith" class="text-body-2 text-medium-emphasis">You signed in with {{ signedInWith }}.</p>
          <p v-if="zitadel && session.profile.login === 'password'" class="text-body-2 text-medium-emphasis">
            Same email on raoulrondinella.dev (verified)? Next time choose <strong>Continue with raoulrondinella.dev</strong>:
            you land in this account with its keys, and the wallet passphrase stays your current password.
          </p>
        </VCardText>
      </VCard>
    </VCol>

    <VCol cols="12" md="7" class="d-flex flex-column ga-6">
      <VAlert v-if="error" type="error" closable @click:close="error = ''">
        {{ error }}
        <div v-if="forgotOffer" class="mt-3">
          <VBtn :to="FORGOT_PASSWORD_LINK" variant="outlined" prepend-icon="mdi-lock-question">Forgot passphrase</VBtn>
        </div>
      </VAlert>
      <VAlert v-if="done" type="success" :text="done" closable @click:close="done = ''" />

      <!-- account that came from GitHub or the single login, still without a passphrase -->
      <VCard v-if="!session.profile.hasPassword" title="Choose a wallet passphrase" prepend-icon="mdi-lock-plus-outline">
        <VCardText>
          <p class="text-body-2 text-medium-emphasis mb-4">
            The passphrase encrypts the wallet keys in the browser: the server never sees them. Keep it apart from the
            password you sign in with: without it the keys cannot be opened.
          </p>
          <VTextField v-model="first.next" :type="type" label="Passphrase" autocomplete="new-password" />
          <VTextField v-model="first.confirm" :type="type" label="Repeat the passphrase" autocomplete="new-password" />
          <VCheckbox v-model="visible" label="Show the passphrases" hide-details density="compact" />
        </VCardText>
        <VCardActions>
          <VBtn color="primary" variant="flat" :loading="busy" :disabled="!first.next || !first.confirm" @click="choose">Choose the passphrase</VBtn>
        </VCardActions>
      </VCard>

      <template v-else>
        <UnlockCard v-if="!isDemo" :key="unlockCard" />
        <VAlert v-else type="info" variant="tonal" text="In the demo the passphrase is handled for you: nothing to type or remember." />
        <VCard v-if="!isDemo" title="Change the wallet passphrase" prepend-icon="mdi-lock-outline">
          <VCardText>
            <p class="text-body-2 text-medium-emphasis mb-4">
              The passphrase protects the keys: when you change it, the accounts are encrypted again in the browser.
              <template v-if="session.profile.login === 'password'">For this account it is also the password you sign in with.</template>
            </p>
            <VTextField v-model="changing.current" :type="type" label="Current passphrase" autocomplete="current-password" />
            <VTextField v-model="changing.next" :type="type" label="New passphrase" autocomplete="new-password" />
            <VTextField v-model="changing.confirm" :type="type" label="Repeat the new passphrase" autocomplete="new-password" />
            <VCheckbox v-model="visible" label="Show the passphrases" hide-details density="compact" />
          </VCardText>
          <VCardActions>
            <VBtn color="primary" variant="flat" :loading="busy" :disabled="!changing.current || !changing.next || !changing.confirm" @click="change">Change the passphrase</VBtn>
          </VCardActions>
        </VCard>

        <VCard v-if="!isDemo" id="password-dimenticata" title="Forgot passphrase" prepend-icon="mdi-lock-question" class="scroll-target">
          <VCardText v-if="withProof">
            <p class="text-body-2 text-medium-emphasis mb-4">
              You signed in with {{ signedInWith }}, so you can choose a new passphrase without the old one. Nothing is
              deleted: the accounts encrypted with the old passphrase stay in the wallet, locked, and open again below
              if it comes back to you.
            </p>
            <VTextField v-model="forgot.next" :type="type" label="New passphrase" autocomplete="new-password" />
            <VTextField v-model="forgot.confirm" :type="type" label="Repeat the new passphrase" autocomplete="new-password" />
          </VCardText>
          <VCardText v-else class="text-body-2">
            <p v-if="byEmail" class="mb-2">
              Log out and, on the sign-in page, choose <strong>Forgot your password?</strong>: you get a link by email
              to choose a new password. Nothing is deleted: the accounts encrypted with the old password stay in the
              wallet, locked, and open again below if it comes back to you.
            </p>
            {{ byEmail ? 'Or log out' : 'Log out' }} and sign in again with <strong>{{ zitadel ? 'Continue with raoulrondinella.dev' : 'Sign in with GitHub' }}</strong>,
            with the same (verified) email: from here you can then choose a new passphrase, without losing the accounts.
          </VCardText>
          <VCardActions>
            <VBtn v-if="withProof" color="primary" variant="flat" :loading="busy" :disabled="!forgot.next || !forgot.confirm" @click="reset">Set the new passphrase</VBtn>
            <VBtn v-else prepend-icon="mdi-logout" @click="logout">Log out</VBtn>
          </VCardActions>
        </VCard>

        <VCard v-if="session.wallet.keystores.length && !isDemo" title="Unlock earlier accounts" prepend-icon="mdi-lock-open-variant-outline">
          <VCardText>
            <p class="text-body-2 text-medium-emphasis mb-4">
              Accounts encrypted with an old passphrase: they open with it and are encrypted again with the current one.
            </p>
            <VTextField v-model="old.old" :type="type" label="Old passphrase" autocomplete="off" />
            <VTextField v-model="old.current" :type="type" label="Current passphrase" autocomplete="current-password" />
          </VCardText>
          <VCardActions>
            <VBtn :loading="busy" :disabled="!old.old || !old.current" @click="recover">Unlock</VBtn>
          </VCardActions>
        </VCard>
      </template>
    </VCol>
  </VRow>
</template>
