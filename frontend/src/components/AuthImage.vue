<script setup>
import { onBeforeUnmount, ref, watch } from 'vue'
import { fetchImageUrl } from '@/api/http'

// /api/files/{id} 需要带 token，这里取回 blob 再显示；组件销毁时释放本地地址
// seq 保证 src 快速切换时只采用最后一次请求的结果，过期的 blob 地址立即释放
const props = defineProps({ src: { type: String, default: '' }, alt: { type: String, default: '' } })
const url = ref('')
const error = ref('')
const loaded = ref(false)
let seq = 0

async function load() {
  const mine = ++seq
  release()
  error.value = ''
  if (!props.src) return
  try {
    const u = await fetchImageUrl(props.src)
    if (mine !== seq) return URL.revokeObjectURL(u)
    url.value = u
  } catch (e) {
    if (mine === seq) error.value = e.message
  }
}

function release() {
  if (url.value) URL.revokeObjectURL(url.value)
  url.value = ''
  loaded.value = false
}

function imageFailed() {
  release()
  error.value = '图片无法显示'
}

watch(() => props.src, load, { immediate: true })
onBeforeUnmount(() => {
  seq++
  release()
})
</script>

<template>
  <img v-if="url" :src="url" :alt="alt" class="auth-img" :class="{ 'auth-img--in': loaded }"
       @load="loaded = true" @error="imageFailed" />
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

img.auth-img {
  opacity: 0;
  transition: opacity var(--dur-slow) var(--ease);
}

img.auth-img--in {
  opacity: 1;
}

.placeholder {
  display: grid;
  place-items: center;
  min-height: 80px;
  color: var(--ink-3);
  font-size: 13px;
}
</style>
