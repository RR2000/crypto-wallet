<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { features, login, logout, session } from '../auth'
import { changeAccountPassword, chooseFirstPassword, recoverLocked, resetForgottenPassword } from '../actions'
import { FORGOT_PASSWORD_LINK, offersReset } from '../passwordHelp'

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

const fromGitHub = computed(() => session.profile?.login === 'github')
// forgotten password by email: only if the server can send mail
const byEmail = ref(false)
onMounted(async () => { byEmail.value = (await features()).passwordReset })
const type = computed(() => (visible.value ? 'text' : 'password'))

async function run(f: Fields, job: () => Promise<string>, checkNew = true): Promise<void> {
  error.value = ''
  forgotOffer.value = false
  done.value = ''
  if (checkNew && f.next.length < MIN) return void (error.value = `The new password must be at least ${MIN} characters long.`)
  if (checkNew && f.next !== f.confirm) return void (error.value = 'The two new passwords do not match.')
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

const choose = () => run(first, async () => { await chooseFirstPassword(first.next); return 'Password chosen: you can now create and import accounts.' })
const change = () => run(changing, async () => { await changeAccountPassword(changing.current, changing.next); return 'Password changed: the wallet is now encrypted with the new one.' })
const reset = () => run(forgot, async () => {
  await resetForgottenPassword(forgot.next)
  return session.wallet.keystores.length
    ? 'New password set. The earlier accounts stay in the wallet, locked: open them again below with the old password.'
    : 'New password set.'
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
          <p v-if="fromGitHub" class="text-body-2 text-medium-emphasis">You signed in with GitHub.</p>
        </VCardText>
      </VCard>
    </VCol>

    <VCol cols="12" md="7" class="d-flex flex-column ga-6">
      <VAlert v-if="error" type="error" closable @click:close="error = ''">
        {{ error }}
        <div v-if="forgotOffer" class="mt-3">
          <VBtn :to="FORGOT_PASSWORD_LINK" variant="outlined" prepend-icon="mdi-lock-question">Forgot password</VBtn>
        </div>
      </VAlert>
      <VAlert v-if="done" type="success" :text="done" closable @click:close="done = ''" />

      <!-- account that came from GitHub, still without a password -->
      <VCard v-if="!session.profile.hasPassword" title="Choose a password" prepend-icon="mdi-lock-plus-outline">
        <VCardText>
          <p class="text-body-2 text-medium-emphasis mb-4">
            The password encrypts the wallet keys in the browser: the server never sees them. It also lets you sign in
            without GitHub.
          </p>
          <VTextField v-model="first.next" :type="type" label="Password" autocomplete="new-password" />
          <VTextField v-model="first.confirm" :type="type" label="Repeat the password" autocomplete="new-password" />
          <VCheckbox v-model="visible" label="Show the passwords" hide-details density="compact" />
        </VCardText>
        <VCardActions>
          <VBtn color="primary" variant="flat" :loading="busy" :disabled="!first.next || !first.confirm" @click="choose">Choose the password</VBtn>
        </VCardActions>
      </VCard>

      <template v-else>
        <VCard title="Change password" prepend-icon="mdi-lock-outline">
          <VCardText>
            <p class="text-body-2 text-medium-emphasis mb-4">
              The password also protects the wallet: when you change it, the accounts are encrypted again in the browser.
            </p>
            <VTextField v-model="changing.current" :type="type" label="Current password" autocomplete="current-password" />
            <VTextField v-model="changing.next" :type="type" label="New password" autocomplete="new-password" />
            <VTextField v-model="changing.confirm" :type="type" label="Repeat the new password" autocomplete="new-password" />
            <VCheckbox v-model="visible" label="Show the passwords" hide-details density="compact" />
          </VCardText>
          <VCardActions>
            <VBtn color="primary" variant="flat" :loading="busy" :disabled="!changing.current || !changing.next || !changing.confirm" @click="change">Change password</VBtn>
          </VCardActions>
        </VCard>

        <VCard id="password-dimenticata" title="Forgot password" prepend-icon="mdi-lock-question" class="scroll-target">
          <VCardText v-if="fromGitHub">
            <p class="text-body-2 text-medium-emphasis mb-4">
              You signed in with GitHub, so you can choose a new password without the old one. Nothing is deleted:
              the accounts encrypted with the old password stay in the wallet, locked, and open again below if it
              comes back to you.
            </p>
            <VTextField v-model="forgot.next" :type="type" label="New password" autocomplete="new-password" />
            <VTextField v-model="forgot.confirm" :type="type" label="Repeat the new password" autocomplete="new-password" />
          </VCardText>
          <VCardText v-else class="text-body-2">
            <p v-if="byEmail" class="mb-2">
              Log out and, on the sign-in page, choose <strong>Forgot your password?</strong>: you get a link by email
              to choose a new password. Nothing is deleted: the accounts encrypted with the old password stay in the
              wallet, locked, and open again below if it comes back to you.
            </p>
            {{ byEmail ? 'Or log out' : 'Log out' }} and sign in again with <strong>Sign in with GitHub</strong>, using a GitHub account with the same
            (verified) email: from here you can then choose a new password, without losing the accounts.
          </VCardText>
          <VCardActions>
            <VBtn v-if="fromGitHub" color="primary" variant="flat" :loading="busy" :disabled="!forgot.next || !forgot.confirm" @click="reset">Set the new password</VBtn>
            <VBtn v-else prepend-icon="mdi-logout" @click="logout">Log out</VBtn>
          </VCardActions>
        </VCard>

        <VCard v-if="session.wallet.keystores.length" title="Unlock earlier accounts" prepend-icon="mdi-lock-open-variant-outline">
          <VCardText>
            <p class="text-body-2 text-medium-emphasis mb-4">
              Accounts encrypted with an old password: they open with it and are encrypted again with the current password.
            </p>
            <VTextField v-model="old.old" :type="type" label="Old password" autocomplete="off" />
            <VTextField v-model="old.current" :type="type" label="Current password" autocomplete="current-password" />
          </VCardText>
          <VCardActions>
            <VBtn :loading="busy" :disabled="!old.old || !old.current" @click="recover">Unlock</VBtn>
          </VCardActions>
        </VCard>
      </template>
    </VCol>
  </VRow>
</template>
