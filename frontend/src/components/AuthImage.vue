<script setup>
import { onBeforeUnmount, ref, watch } from 'vue'
import { fetchImageUrl } from '@/api/http'

// /api/files/{id} 需要带 token，这里取回 blob 再显示；组件销毁时释放本地地址
const props = defineProps({ src: { type: String, default: '' }, alt: { type: String, default: '' } })
const url = ref('')
const error = ref('')

async function load() {
  release()
  error.value = ''
  if (!props.src) return
  try {
    url.value = await fetchImageUrl(props.src)
  } catch (e) {
    error.value = e.message
  }
}

function release() {
  if (url.value) URL.revokeObjectURL(url.value)
  url.value = ''
}

watch(() => props.src, load, { immediate: true })
onBeforeUnmount(release)
</script>

<template>
  <img v-if="url" :src="url" :alt="alt" class="auth-img" />
  <div v-else class="auth-img placeholder">{{ error || '图片加载中…' }}</div>
</template>

<style scoped>
.auth-img {
  display: block;
  max-width: 100%;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--paper-sunk);
}

.placeholder {
  display: grid;
  place-items: center;
  min-height: 80px;
  color: var(--ink-3);
  font-size: 13px;
}
</style>
