<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { demoPassphrase, login, session } from '../auth'
import { editAccounts, renameAndSelect, unlock } from '../actions'
import PasswordDialog from '../components/PasswordDialog.vue'
import { FORGOT_PASSWORD_LINK, offersReset } from '../passwordHelp'
import { EXPLORER_URL, FAUCET_URL, NETWORK_NAME } from '../config'
import { addressOf, balanceOf, fromMnemonic, fromPrivateKey, newAccount, slotAddress } from '../wallet'

const LOCKED_TEXT = 'This account is encrypted with an earlier passphrase: open it again from Account, with the old passphrase.'

type Pending =
  | { kind: 'create' }
  | { kind: 'delete'; index: number }
  | { kind: 'show'; index: number }
  | { kind: 'privateKey' }
  | { kind: 'mnemonic' }

const busy = ref(false)
const error = ref('')
// passphrase rejected for whoever signed in with GitHub or the single login: under the error, the button to choose a new one
const forgotOffer = ref(false)
const done = ref('')
const pending = ref<Pending | null>(null)
const dialog = ref(false)
const shownKey = ref('')

const names = ref<string[]>([])
const balances = ref<Record<string, string>>({})
const privateKeyInput = ref('')
const mnemonicInput = ref('')
const mnemonicIndex = ref(0)

const accounts = computed(() => session.wallet.keystores.map((k, i) => ({ index: i, address: addressOf(k) })))
const namesChanged = computed(() => names.value.some((n, i) => n !== session.wallet.names[i]))

watch(() => session.wallet, async (w) => {
  names.value = [...w.names]
  for (const a of accounts.value) {
    if (balances.value[a.address] === undefined) {
      balances.value[a.address] = '…'
      balances.value[a.address] = await balanceOf(a.address).catch(() => 'n/a')
    }
  }
}, { immediate: true })

const dialogTitle = computed(() => {
  switch (pending.value?.kind) {
    case 'create': return 'New account'
    case 'delete': return 'Delete the account?'
    case 'show': return 'Show the private key?'
    default: return 'Import account'
  }
})

function ask(p: Pending): void {
  error.value = ''
  forgotOffer.value = false
  done.value = ''
  pending.value = p
  // a demo sandbox needs no passphrase: this tab keeps the one of the sandbox and uses it at once
  if (session.profile?.login === 'demo') {
    const demo = demoPassphrase()
    if (demo) {
      void onPassword(demo)
    } else {
      pending.value = null
      error.value = 'This demo was opened in another tab, which keeps its key: go on there, or leave the demo and open a new one.'
    }
    return
  }
  dialog.value = true
}

async function run(label: string, job: () => Promise<void>): Promise<void> {
  busy.value = true
  error.value = ''
  forgotOffer.value = false
  done.value = ''
  try {
    await job()
    done.value = label
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
    forgotOffer.value = offersReset(e)
  } finally {
    busy.value = false
  }
}

async function onPassword(password: string): Promise<void> {
  const p = pending.value
  pending.value = null
  if (!p) return
  if (p.kind === 'show') {
    await run('', async () => {
      const account = (await unlock(password))[p.index].account
      if (!account) throw new Error(LOCKED_TEXT)
      shownKey.value = account.privateKey
    })
    return
  }
  if (p.kind === 'create') {
    await run('Account created.', () => editAccounts(password, (list, n) => { list.push({ account: newAccount() }); n.push(`Account ${list.length}`) }))
  } else if (p.kind === 'delete') {
    await run('Account deleted.', () => editAccounts(password, (list, n) => { list.splice(p.index, 1); n.splice(p.index, 1) }))
  } else {
    const account = p.kind === 'privateKey' ? () => fromPrivateKey(privateKeyInput.value) : () => fromMnemonic(mnemonicInput.value, mnemonicIndex.value)
    await run('Account imported.', () => editAccounts(password, (list, n) => {
      const a = account()
      if (list.some((s) => slotAddress(s) === a.address)) throw new Error('This account is already in the wallet.')
      list.push({ account: a })
      n.push(`Account ${list.length}`)
    }))
    privateKeyInput.value = ''
    mnemonicInput.value = ''
    mnemonicIndex.value = 0
  }
}

function saveNames(): Promise<void> {
  return run('Names saved.', () => renameAndSelect(names.value.map((n, i) => n.trim() || `Account ${i + 1}`), session.wallet.inUse))
}

function select(index: number): Promise<void> {
  return run('', () => renameAndSelect(session.wallet.names, index))
}
</script>

<template>
  <div v-if="!session.ready" class="text-center py-16"><VProgressCircular indeterminate color="primary" /></div>

  <VCard v-else-if="!session.profile" title="My wallet" class="mx-auto" max-width="32rem">
    <VCardText>Log in to see and manage your accounts.</VCardText>
    <VCardActions><VBtn color="primary" variant="flat" @click="login">Log in</VBtn></VCardActions>
  </VCard>

  <template v-else>
    <div class="d-flex flex-wrap align-center ga-2 mb-4">
      <h1 class="text-h5 font-weight-bold mr-auto">My wallet</h1>
      <VChip prepend-icon="mdi-lan" variant="tonal">{{ NETWORK_NAME }}</VChip>
      <VBtn :href="FAUCET_URL" rel="noopener" variant="text" prepend-icon="mdi-water-outline">Test ETH</VBtn>
    </div>

    <VAlert v-if="!session.profile.hasPassword" type="info" variant="tonal" class="mb-4">
      Before creating or importing accounts, choose a wallet passphrase. It encrypts the keys in the browser, the
      server never sees them.
      <div class="mt-3"><VBtn to="/account" color="primary" variant="flat">Choose the passphrase</VBtn></div>
    </VAlert>
    <VAlert v-if="error" type="error" closable class="mb-4" @click:close="error = ''">
      {{ error }}
      <div v-if="forgotOffer" class="mt-3">
        <VBtn :to="FORGOT_PASSWORD_LINK" variant="outlined" prepend-icon="mdi-lock-question">Forgot passphrase</VBtn>
      </div>
    </VAlert>
    <VAlert v-if="done" type="success" :text="done" closable class="mb-4" @click:close="done = ''" />

    <VCard class="mb-6">
      <VCardText v-if="accounts.length === 0" class="text-body-1">
        The wallet is empty: create a new account or import one below.
      </VCardText>
      <VList v-else lines="three" class="py-0">
        <template v-for="a in accounts" :key="a.address">
          <VDivider v-if="a.index > 0" />
          <VListItem class="py-3">
            <template #prepend>
              <VBtn
                :icon="a.index === session.wallet.inUse ? 'mdi-radiobox-marked' : 'mdi-radiobox-blank'"
                :color="a.index === session.wallet.inUse ? 'primary' : undefined"
                variant="text"
                :aria-label="`Use ${names[a.index]}`"
                :disabled="busy"
                @click="select(a.index)"
              />
            </template>
            <VTextField v-model="names[a.index]" label="Name" hide-details density="compact" class="mb-2" style="max-width: 20rem" />
            <div class="mono text-body-2">
              <a :href="EXPLORER_URL + a.address" rel="noopener" class="text-medium-emphasis">{{ a.address }}</a>
            </div>
            <div class="text-subtitle-1 font-weight-medium">{{ balances[a.address] ?? '…' }} ETH</div>
            <VChip v-if="session.locked.includes(a.address)" size="small" prepend-icon="mdi-lock-outline" class="mt-1" to="/account">
              Locked: encrypted with an earlier passphrase
            </VChip>
            <template #append>
              <div class="d-flex flex-column flex-sm-row">
                <VBtn icon="mdi-eye-outline" variant="text" aria-label="Show private key" :disabled="busy" @click="ask({ kind: 'show', index: a.index })" />
                <VBtn icon="mdi-delete-outline" variant="text" color="error" aria-label="Delete account" :disabled="busy" @click="ask({ kind: 'delete', index: a.index })" />
              </div>
            </template>
          </VListItem>
        </template>
      </VList>
      <VDivider />
      <VCardActions class="flex-wrap ga-2 pa-4">
        <VBtn color="primary" variant="flat" prepend-icon="mdi-plus" :loading="busy" @click="ask({ kind: 'create' })">New account</VBtn>
        <VBtn v-if="namesChanged" prepend-icon="mdi-content-save-outline" :disabled="busy" @click="saveNames">Save the names</VBtn>
      </VCardActions>
    </VCard>

    <VRow>
      <VCol cols="12" md="6">
        <VCard title="Import a private key" prepend-icon="mdi-key-outline">
          <VCardText>
            <VTextField v-model="privateKeyInput" label="Private key (0x…)" autocomplete="off" class="mono" />
          </VCardText>
          <VCardActions>
            <VBtn :disabled="!privateKeyInput || busy" @click="ask({ kind: 'privateKey' })">Import</VBtn>
          </VCardActions>
        </VCard>
      </VCol>
      <VCol cols="12" md="6">
        <VCard title="Import from a mnemonic phrase" prepend-icon="mdi-text-box-outline">
          <VCardText>
            <VTextarea v-model="mnemonicInput" label="Phrase of 12 or 24 words" rows="2" auto-grow variant="outlined" autocomplete="off" />
            <VTextField v-model.number="mnemonicIndex" label="Account number (0 = the first)" type="number" min="0" />
          </VCardText>
          <VCardActions>
            <VBtn :disabled="!mnemonicInput || busy" @click="ask({ kind: 'mnemonic' })">Import</VBtn>
          </VCardActions>
        </VCard>
      </VCol>
    </VRow>

    <PasswordDialog
      v-model="dialog"
      :title="dialogTitle"
      :danger="pending?.kind === 'delete' || pending?.kind === 'show'"
      :text="pending?.kind === 'show' ? 'Whoever has the private key controls the account: do not show it in front of others.' : undefined"
      @confirm="onPassword"
    />

    <VDialog :model-value="!!shownKey" max-width="36rem" @update:model-value="shownKey = ''">
      <VCard title="Private key">
        <VCardText class="mono">{{ shownKey }}</VCardText>
        <VCardActions><VSpacer /><VBtn @click="shownKey = ''">Close</VBtn></VCardActions>
      </VCard>
    </VDialog>

    <VOverlay :model-value="busy" class="align-center justify-center" persistent>
      <VProgressCircular indeterminate color="primary" size="56" />
    </VOverlay>
  </template>
</template>
