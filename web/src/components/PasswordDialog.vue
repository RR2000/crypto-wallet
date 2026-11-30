<script setup lang="ts">
// Asks for the wallet passphrase before an operation that touches the keys. It can also come from a passkey of the
// account, or from this device if it was told to remember it (unlock.ts); the passphrase typed in always works.
import { computed, ref, watch } from 'vue'
import { listUnlockKeys, session } from '../auth'
import { canResetWithoutOld, FORGOT_PASSWORD_LINK } from '../passwordHelp'
import { passkeysAvailable, passphraseFromPasskey, recallFromDevice, REMEMBER_DAYS, type UnlockKey } from '../unlock'

const open = defineModel<boolean>({ default: false })
defineProps<{ title: string; text?: string; danger?: boolean }>()
const emit = defineEmits<{ confirm: [password: string] }>()

const password = ref('')
const visible = ref(false)
const remember = ref(false)
// the passphrase came from this device: said in the dialog, no checkbox
const fromDevice = ref(false)
const passkeys = ref<UnlockKey[]>([])
const passkeyBusy = ref(false)
const passkeyError = ref('')
// signed in with GitHub or the single login: a forgotten passphrase can be replaced without the old one
const forgotLink = computed(() => canResetWithoutOld(session.profile))
const account = computed(() => session.profile?.email ?? '')

watch(open, async (v) => {
  if (!v) {
    password.value = ''
    visible.value = false
    remember.value = false
    fromDevice.value = false
    passkeyError.value = ''
    return
  }
  const remembered = await recallFromDevice(account.value)
  if (remembered && open.value && !password.value) {
    password.value = remembered
    fromDevice.value = true
  }
  passkeys.value = passkeysAvailable() ? await listUnlockKeys().catch(() => []) : []
})

async function usePasskey(): Promise<void> {
  passkeyError.value = ''
  passkeyBusy.value = true
  try {
    password.value = await passphraseFromPasskey(account.value, passkeys.value)
    confirm()
  } catch (e) {
    // closed by the user, no PRF, another passkey: say it, the passphrase stays there
    passkeyError.value = e instanceof Error && e.name !== 'NotAllowedError' ? e.message : 'The passkey was not used.'
  } finally {
    passkeyBusy.value = false
  }
}

function confirm(): void {
  if (!password.value) return
  const p = password.value
  session.rememberNext = remember.value && !fromDevice.value
  session.fromDevice = fromDevice.value
  open.value = false
  emit('confirm', p)
}
</script>

<template>
  <VDialog v-model="open" max-width="28rem">
    <VCard :title="title">
      <VCardText>
        <p v-if="text" class="mb-4">{{ text }}</p>
        <template v-if="passkeys.length">
          <VBtn block color="primary" variant="tonal" prepend-icon="mdi-fingerprint" class="mb-2" :loading="passkeyBusy" @click="usePasskey">
            Unlock with a passkey
          </VBtn>
          <VAlert v-if="passkeyError" type="warning" variant="tonal" density="compact" class="mb-2" :text="passkeyError" />
          <p class="text-body-2 text-medium-emphasis mb-3">Or type the passphrase:</p>
        </template>
        <VTextField
          v-model="password"
          :type="visible ? 'text' : 'password'"
          :append-inner-icon="visible ? 'mdi-eye-off-outline' : 'mdi-eye-outline'"
          label="Wallet passphrase"
          autocomplete="current-password"
          autofocus
          @click:append-inner="visible = !visible"
          @keydown.enter="confirm"
          @update:model-value="fromDevice = false"
        />
        <p v-if="fromDevice" class="text-body-2 text-medium-emphasis">
          Filled in by this device, which remembers the passphrase (Account, "This device").
        </p>
        <VCheckbox v-else v-model="remember" density="compact" hide-details
                   :label="`Remember on this device for ${REMEMBER_DAYS} days`" />
        <p v-if="remember" class="text-body-2 text-medium-emphasis">
          Only this browser on this device keeps it, encrypted; the other devices still ask.
        </p>
        <div v-if="forgotLink" class="text-body-2 mt-2">
          <RouterLink :to="FORGOT_PASSWORD_LINK" @click="open = false">Forgot the passphrase?</RouterLink>
          <span class="text-medium-emphasis"> You can choose a new one without losing the accounts.</span>
        </div>
      </VCardText>
      <VCardActions>
        <VSpacer />
        <VBtn @click="open = false">Cancel</VBtn>
        <VBtn :color="danger ? 'error' : 'primary'" variant="flat" :disabled="!password" @click="confirm">Confirm</VBtn>
      </VCardActions>
    </VCard>
  </VDialog>
</template>
