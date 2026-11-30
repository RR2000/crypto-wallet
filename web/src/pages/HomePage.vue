<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { features, login, session } from '../auth'
import { FAUCET_URL, NETWORK_NAME, REPO_URL, THESIS_URL } from '../config'
import { addressOf, balanceOf } from '../wallet'

const inUse = computed(() => {
  const k = session.wallet.keystores[session.wallet.inUse]
  return k ? { name: session.wallet.names[session.wallet.inUse], address: addressOf(k) } : null
})
const balance = ref('')
// "Try the demo" only where the server offers it
const demo = ref(false)
onMounted(async () => { demo.value = (await features()).demo })

watch(inUse, async (a) => {
  balance.value = ''
  if (a) balance.value = await balanceOf(a.address).catch(() => 'not available')
}, { immediate: true })
</script>

<template>
  <VRow>
    <VCol cols="12" md="7">
      <h1 class="text-h4 font-weight-bold mb-2">An Ethereum wallet with just an email and a password</h1>
      <p class="text-body-1 mb-4">
        An OAuth2 / OpenID Connect provider that also manages cryptographic wallets: sign in as on any other
        site and your Ethereum accounts are already there, on every device. The private keys are encrypted in the
        browser with your wallet passphrase, the server keeps only encrypted data.
      </p>
      <p class="text-body-2 text-medium-emphasis mb-6">
        It is the project of my bachelor's thesis in Computer Science at the University of Turin, carried out at ALTEN.
        Network: <strong>{{ NETWORK_NAME }}</strong>. The ETH here are worth nothing: do not import keys with real funds.
      </p>
      <div class="d-flex flex-wrap ga-3">
        <VBtn v-if="!session.profile" color="primary" variant="flat" size="large" prepend-icon="mdi-login" @click="login">
          Log in or sign up
        </VBtn>
        <VBtn v-else color="primary" variant="flat" size="large" to="/wallet" prepend-icon="mdi-wallet-outline">
          My wallet
        </VBtn>
        <VBtn v-if="!session.profile && demo" to="/demo" variant="outlined" color="primary" size="large" prepend-icon="mdi-flask-outline">
          Try the demo
        </VBtn>
        <VBtn :href="THESIS_URL" variant="tonal" size="large" prepend-icon="mdi-file-document-outline" rel="noopener">The thesis (PDF, Italian)</VBtn>
        <VBtn :href="REPO_URL" variant="text" size="large" prepend-icon="mdi-github" rel="noopener">Code</VBtn>
      </div>
    </VCol>

    <VCol cols="12" md="5">
      <VCard v-if="session.profile" title="Account in use" prepend-icon="mdi-account-circle-outline">
        <VCardText v-if="inUse">
          <div class="text-subtitle-1 font-weight-medium">{{ inUse.name }}</div>
          <div class="mono text-body-2 mb-2">{{ inUse.address }}</div>
          <div class="text-h5">{{ balance || '…' }} <span class="text-body-1">ETH</span></div>
        </VCardText>
        <VCardText v-else>
          No accounts yet: create one from the wallet page.
        </VCardText>
        <VCardActions>
          <VBtn to="/wallet">Manage</VBtn>
          <VBtn :href="FAUCET_URL" rel="noopener" prepend-icon="mdi-water-outline">Test ETH</VBtn>
        </VCardActions>
      </VCard>
      <VCard v-else variant="tonal" title="How it works">
        <VCardText>
          <ol class="pl-4">
            <li>Log in or sign up on the authorization server (OAuth2 + PKCE), also with the single login of raoulrondinella.dev.</li>
            <li>The web app receives your encrypted wallet together with the profile.</li>
            <li>You decrypt it in the browser with your wallet passphrase only when needed: to create, import or show a key.</li>
          </ol>
        </VCardText>
      </VCard>
    </VCol>
  </VRow>
</template>
