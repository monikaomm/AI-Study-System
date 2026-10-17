<script setup>
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

// 尚未实现的页面占位（第一轮先确认登录页与学生首页的视觉）
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

function logout() {
  auth.clear()
  router.replace('/login')
}
</script>

<template>
  <div class="pending">
    <h1 class="serif">{{ route.meta.title || '这一页' }}</h1>
    <p class="muted">这一页还在做，确认首页样式后接着实现。</p>
    <p>
      <a href="#" @click.prevent="router.back()">返回</a>
      <span class="muted"> · </span>
      <button class="link-btn" type="button" @click="logout">退出登录</button>
    </p>
  </div>
</template>

<style scoped>
.pending {
  max-width: 480px;
  margin: 0 auto;
  padding: 48px var(--gutter);
}

h1 {
  font-size: 22px;
  margin-bottom: 8px;
}
</style>
