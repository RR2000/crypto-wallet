<script setup lang="ts">
import { useTheme } from 'vuetify'
import { computed } from 'vue'
import { demoPassphrase, login, logout, session } from './auth'
import { NETWORK_NAME, REPO_URL } from './config'

const theme = useTheme()
// a demo sandbox: a banner says what it is, how long it lasts and its passphrase
const demo = computed(() => (session.profile?.login === 'demo' ? { passphrase: demoPassphrase() } : null))

function toggleTheme(): void {
  theme.global.name.value = theme.global.current.value.dark ? 'light' : 'dark'
}
</script>

<template>
  <VApp>
    <VAppBar flat border="b" density="comfortable">
      <VAppBarTitle>
        <RouterLink to="/" class="brand">
          <VIcon icon="mdi-ethereum" color="primary" class="mr-1" />Crypto Wallet
        </RouterLink>
      </VAppBarTitle>
      <template v-if="session.profile">
        <VBtn to="/wallet" prepend-icon="mdi-wallet-outline" class="d-none d-sm-flex">My wallet</VBtn>
        <VBtn to="/wallet" icon="mdi-wallet-outline" class="d-sm-none" aria-label="My wallet" />
        <VBtn to="/account" prepend-icon="mdi-account-cog-outline" class="d-none d-sm-flex">Account</VBtn>
        <VBtn to="/account" icon="mdi-account-cog-outline" class="d-sm-none" aria-label="Account" />
      </template>
      <VBtn
        :icon="theme.global.current.value.dark ? 'mdi-weather-sunny' : 'mdi-weather-night'"
        aria-label="Light or dark theme"
        @click="toggleTheme"
      />
      <VBtn v-if="session.profile" icon="mdi-logout" aria-label="Log out" @click="logout" />
      <VBtn v-else-if="session.ready" color="primary" variant="flat" class="mr-2" @click="login">Log in</VBtn>
    </VAppBar>

    <VMain>
      <VAlert v-if="demo" type="info" variant="tonal" density="compact" rounded="0" class="demo-banner" icon="mdi-flask-outline">
        Demo sandbox on {{ NETWORK_NAME }}, deleted within 24 hours: test ETH only, never a real key.
        <span v-if="demo.passphrase">Wallet passphrase: <code class="mono">{{ demo.passphrase }}</code>.</span>
        <a href="#" class="ml-1" @click.prevent="logout">Leave the demo</a>
      </VAlert>
      <VContainer class="page">
        <RouterView />
      </VContainer>
    </VMain>

    <VFooter class="justify-center text-medium-emphasis text-caption">
      Thesis project, University of Turin ·&nbsp;<a :href="REPO_URL" rel="noopener">code on GitHub</a>
    </VFooter>
  </VApp>
</template>

<style>
.brand {
  color: inherit;
  text-decoration: none;
  font-weight: 600;
}
.page {
  max-width: 64rem;
}
/* cards reached through an #anchor do not end up under the top bar */
.scroll-target {
  scroll-margin-top: 5rem;
}
.mono {
  font-family: ui-monospace, 'Cascadia Mono', Menlo, monospace;
  overflow-wrap: anywhere;
}
</style>
