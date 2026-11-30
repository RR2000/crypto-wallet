<script setup lang="ts">
// Asks for the wallet passphrase before an operation that touches the keys.
import { computed, ref, watch } from 'vue'
import { demoPassphrase, session } from '../auth'
import { canResetWithoutOld, FORGOT_PASSWORD_LINK } from '../passwordHelp'

const open = defineModel<boolean>({ default: false })
defineProps<{ title: string; text?: string; danger?: boolean }>()
const emit = defineEmits<{ confirm: [password: string] }>()

const password = ref('')
const visible = ref(false)
// signed in with GitHub or the single login: a forgotten passphrase can be replaced without the old one
const forgotLink = computed(() => canResetWithoutOld(session.profile))
// demo sandbox: its passphrase is not a secret, it is filled in
const demo = computed(() => (session.profile?.login === 'demo' ? demoPassphrase() : ''))

watch(open, (v) => {
  if (v && demo.value) password.value = demo.value
})

watch(open, (v) => {
  if (!v) {
    password.value = ''
    visible.value = false
  }
})

function confirm(): void {
  if (!password.value) return
  const p = password.value
  open.value = false
  emit('confirm', p)
}
</script>

<template>
  <VDialog v-model="open" max-width="28rem">
    <VCard :title="title">
      <VCardText>
        <p v-if="text" class="mb-4">{{ text }}</p>
        <VTextField
          v-model="password"
          :type="visible ? 'text' : 'password'"
          :append-inner-icon="visible ? 'mdi-eye-off-outline' : 'mdi-eye-outline'"
          label="Wallet passphrase"
          autocomplete="current-password"
          autofocus
          @click:append-inner="visible = !visible"
          @keydown.enter="confirm"
        />
        <p v-if="demo" class="text-body-2 text-medium-emphasis">Demo: the passphrase of this sandbox is already filled in.</p>
        <div v-if="forgotLink" class="text-body-2">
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
