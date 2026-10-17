<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'

const route = useRoute()
const tabs = [
  { name: 'home', to: '/student', label: '首页', icon: 'home' },
  { name: 'wrong', to: '/student/wrong-book', label: '错题本', icon: 'notebook' },
  { name: 'practice', to: '/student/practice', label: '练习', icon: 'pencil' },
  { name: 'plan', to: '/student/plan', label: '方案', icon: 'calendar' },
]
// 只有四个主栏目显示底部导航；进入二级页面（录题、详情等）时隐藏
const active = computed(() => route.meta.tab)
</script>

<template>
  <div class="student-shell" :class="{ 'has-tabbar': active }">
    <router-view />
    <van-tabbar v-if="active" :model-value="active" route :border="false" class="tabbar" safe-area-inset-bottom>
      <van-tabbar-item v-for="t in tabs" :key="t.name" :name="t.name" :to="t.to" replace>
        <template #icon>
          <AppIcon :name="t.icon" :size="22" />
        </template>
        {{ t.label }}
      </van-tabbar-item>
    </van-tabbar>
  </div>
</template>

<style scoped>
/* 手机宽度为主；桌面上居中成一列，两边露出纸色 */
.student-shell {
  max-width: 480px;
  min-height: 100vh;
  margin: 0 auto;
  background: var(--paper);
}

.student-shell.has-tabbar {
  padding-bottom: calc(56px + env(safe-area-inset-bottom));
}

.tabbar {
  left: 50%;
  max-width: 480px;
  transform: translateX(-50%);
  border-top: 1px solid var(--rule);
}

.tabbar :deep(.van-tabbar-item__text) {
  margin-top: 2px;
  font-size: 11px;
}
</style>
