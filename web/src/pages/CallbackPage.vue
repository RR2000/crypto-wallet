<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { newAccount } from '../wallet'
import { completeLogin, demoPassphrase, session } from '../auth'
import { editAccounts } from '../actions'

const router = useRouter()
const error = ref('')

onMounted(async () => {
  try {
    await completeLogin()
    session.ready = true
    // a new demo sandbox: its first account, made here in the browser with the passphrase of the sandbox
    const passphrase = demoPassphrase()
    if (session.profile?.login === 'demo' && passphrase && session.wallet.keystores.length === 0) {
      await editAccounts(passphrase, (list, names) => {
        list.push({ account: newAccount() })
        names.push('Demo account')
      })
    }
    await router.replace('/wallet')
  } catch (e) {
    session.ready = true
    error.value = e instanceof Error ? e.message : String(e)
  }
})
</script>

<template>
  <div class="text-center py-16">
    <template v-if="error">
      <VAlert type="error" :text="`Login failed: ${error}`" class="mb-4 text-left" />
      <VBtn to="/">Back to home</VBtn>
    </template>
    <VProgressCircular v-else indeterminate color="primary" />
  </div>
</template>
