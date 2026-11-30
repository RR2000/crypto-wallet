<script setup lang="ts">
// Account page: unlock the wallet without typing the passphrase, with a passkey or on this device (unlock.ts).
import { computed, onMounted, ref } from 'vue'
import { addUnlockKey, listUnlockKeys, removeUnlockKey, session, verifyPassword } from '../auth'
import {
  confirmPasskey,
  createPasskey,
  forgetDevice,
  NoPrfError,
  passkeysAvailable,
  rememberedUntil,
  type NewUnlockKey,
  type PendingPasskey,
  type UnlockKey,
} from '../unlock'

const supported = passkeysAvailable()
const keys = ref<UnlockKey[]>([])
const label = ref('')
const passphrase = ref('')
const busy = ref(false)
const error = ref('')
const done = ref('')
const until = ref<Date | null>(null)
// registered on the device, the PRF secret still to come (Safari wants a second click)
const pending = ref<PendingPasskey | null>(null)
const account = computed(() => session.profile?.email ?? '')

async function load(): Promise<void> {
  until.value = await rememberedUntil(account.value)
  if (supported) keys.value = await listUnlockKeys().catch(() => [])
}
onMounted(load)

function guessLabel(): string {
  const ua = navigator.userAgent
  if (/iPhone/.test(ua)) return 'iPhone'
  if (/iPad/.test(ua)) return 'iPad'
  if (/Android/.test(ua)) return 'Android'
  if (/Mac OS X/.test(ua)) return 'Mac'
  if (/Windows/.test(ua)) return 'Windows'
  return 'Passkey'
}

async function save(made: NewUnlockKey): Promise<void> {
  await addUnlockKey({ label: label.value.trim() || guessLabel(), ...made })
  passphrase.value = ''
  label.value = ''
  pending.value = null
  done.value = 'Passkey added: from now on "Unlock with a passkey" opens the wallet. The passphrase keeps working.'
  await load()
}

async function attempt(job: () => Promise<void>): Promise<void> {
  error.value = ''
  done.value = ''
  busy.value = true
  try {
    await job()
  } catch (e) {
    if (e instanceof NoPrfError) {
      pending.value = null
      error.value = e.message
    } else if (e instanceof Error && (e.name === 'NotAllowedError' || e.name === 'AbortError')) {
      error.value = pending.value ? 'The passkey was not confirmed: try again, or remove it from the device.' : 'No passkey was added.'
    } else if (e instanceof Error && e.name === 'InvalidStateError') {
      error.value = 'This device already has a passkey for this wallet.'
    } else {
      error.value = e instanceof Error ? e.message : String(e)
    }
  } finally {
    busy.value = false
  }
}

const add = () => attempt(async () => {
  if (!(await verifyPassword(passphrase.value))) throw new Error('The passphrase does not match the wallet's.')
  const r = await createPasskey(account.value, passphrase.value, keys.value.map((k) => k.credentialId))
  if ('made' in r) await save(r.made)
  else pending.value = r.pending
})

const confirm = () => attempt(async () => {
  if (pending.value) await save(await confirmPasskey(pending.value, account.value, passphrase.value))
})

async function remove(k: UnlockKey): Promise<void> {
  error.value = ''
  done.value = ''
  try {
    await removeUnlockKey(k.id)
    done.value = `"${k.label}" removed. It may stay in the passkey list of the device: there it can be deleted too.`
    await load()
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  }
}

async function forget(): Promise<void> {
  await forgetDevice(account.value)
  done.value = 'This device does not remember the passphrase any more.'
  await load()
}
</script>

<template>
  <VCard title="Unlock without typing the passphrase" prepend-icon="mdi-fingerprint">
    <VCardText>
      <p class="text-body-2 mb-2">
        A passkey (Face ID, Touch ID, Windows Hello, your phone) can open the wallet instead of the passphrase. It keeps
        the passphrase encrypted with a secret that never leaves the passkey: this server stores only data it cannot
        read. The keys stay encrypted with the passphrase as before.
      </p>
      <p class="text-body-2 text-medium-emphasis mb-4">
        The passphrase stays the way back: keep it, it always works. A new passphrase removes the passkeys and what the
        devices remember (they hold the old one): add them again after.
      </p>

      <VAlert v-if="error" type="warning" variant="tonal" class="mb-3" :text="error" closable @click:close="error = ''" />
      <VAlert v-if="done" type="success" variant="tonal" class="mb-3" :text="done" closable @click:close="done = ''" />
      <VAlert v-if="pending" type="info" variant="tonal" class="mb-3">
        One more step: confirm the new passkey once, so that it can keep the passphrase.
        <div class="mt-2"><VBtn color="primary" variant="flat" :loading="busy" @click="confirm">Confirm the passkey</VBtn></div>
      </VAlert>

      <template v-if="supported">
        <VList v-if="keys.length" density="compact" class="mb-2">
          <VListItem v-for="k in keys" :key="k.id" :title="k.label" :subtitle="`added ${new Date(k.createdAt).toLocaleDateString()}`"
                     prepend-icon="mdi-key-variant">
            <template #append>
              <VBtn variant="text" color="error" size="small" @click="remove(k)">Remove</VBtn>
            </template>
          </VListItem>
        </VList>
        <p v-else class="text-body-2 mb-2">No passkey unlocks this wallet yet.</p>
        <VTextField v-model="label" label="Name of the passkey (optional)" :placeholder="guessLabel()" autocomplete="off" :readonly="!!pending" />
        <VTextField v-model="passphrase" type="password" label="Current passphrase" autocomplete="current-password" :readonly="!!pending" />
        <p class="text-body-2 text-medium-emphasis">
          Works with an iPhone or iPad with iOS 18 or later, Safari on a Mac (macOS 15 or later) and Chrome. Some older
          browsers, Android phones and Windows Hello cannot: the wallet says so and nothing changes.
        </p>
      </template>
      <p v-else class="text-body-2">This browser has no passkeys: the passphrase stays the way to unlock.</p>

      <VDivider class="my-4" />
      <div class="text-subtitle-2 mb-1">This device</div>
      <p v-if="until" class="text-body-2">
        This browser remembers the passphrase until {{ until.toLocaleDateString() }}, on this device only.
      </p>
      <p v-else class="text-body-2 text-medium-emphasis">
        This device does not remember the passphrase. To have it remembered for 30 days, tick "Remember on this device"
        when you type it; the other devices keep asking.
      </p>
    </VCardText>
    <VCardActions class="flex-wrap">
      <VBtn v-if="supported" color="primary" variant="flat" :loading="busy" :disabled="!passphrase || !!pending" @click="add">Add a passkey to unlock</VBtn>
      <VBtn v-if="until" prepend-icon="mdi-cellphone-remove" @click="forget">Forget this device</VBtn>
    </VCardActions>
  </VCard>
</template>
