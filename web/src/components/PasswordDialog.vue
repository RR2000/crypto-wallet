<script setup lang="ts">
// Asks for the account password before an operation that touches the keys.
import { computed, ref, watch } from 'vue'
import { session } from '../auth'
import { canResetWithoutOld, FORGOT_PASSWORD_LINK } from '../passwordHelp'

const open = defineModel<boolean>({ default: false })
defineProps<{ title: string; text?: string; danger?: boolean }>()
const emit = defineEmits<{ confirm: [password: string] }>()

const password = ref('')
const visible = ref(false)
// signed in with GitHub: if they do not remember the password they can choose a new one without the old one
const forgotLink = computed(() => canResetWithoutOld(session.profile))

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
          label="Account password"
          autocomplete="current-password"
          autofocus
          @click:append-inner="visible = !visible"
          @keydown.enter="confirm"
        />
        <div v-if="forgotLink" class="text-body-2">
          <RouterLink :to="FORGOT_PASSWORD_LINK" @click="open = false">Forgot password?</RouterLink>
          <span class="text-medium-emphasis"> You signed in with GitHub: you can choose a new one without losing the accounts.</span>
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
