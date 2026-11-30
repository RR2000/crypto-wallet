<script setup lang="ts">
// "Try the demo" (link of the showcase and of the CV): a sandbox of one's own, opened at once.
import { onMounted, ref } from 'vue'
import { startDemo } from '../auth'

const error = ref('')

onMounted(async () => {
  error.value = await startDemo()
})
</script>

<template>
  <div class="text-center py-16">
    <template v-if="error">
      <VAlert type="warning" :text="error" class="mb-4 text-left mx-auto" max-width="32rem" />
      <VBtn to="/">Back to home</VBtn>
    </template>
    <template v-else>
      <VProgressCircular indeterminate color="primary" class="mb-4" />
      <p class="text-body-1">Opening a demo wallet for you…</p>
    </template>
  </div>
</template>
