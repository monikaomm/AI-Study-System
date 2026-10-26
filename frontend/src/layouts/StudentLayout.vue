<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'

const route = useRoute()
const router = useRouter()

const tabs = [
  { name: 'home', to: '/student', label: '首页', icon: 'home' },
  { name: 'wrong', to: '/student/wrong-book', label: '错题本', icon: 'notebook' },
  { name: 'practice', to: '/student/practice', label: '练习', icon: 'pencil' },
  { name: 'plan', to: '/student/plan', label: '方案', icon: 'calendar' },
]
// 只有四个主栏目显示底部导航；进入二级页面（录题、详情等）时隐藏
const active = computed(() => route.meta.tab)

/**
 * 不用 van-tabbar 的 route 模式。它是拿 $route.matched 逐条比对路径的，
 * 而 /student 本身就是父路由记录，访问 /student/wrong-book 时 matched 里同时有
 * /student 与 /student/wrong-book，于是「首页」永远高亮，并且这个分支一旦命中
 * 传进去的 model-value 就被忽略（见 tabbar-item 源码 isActive 的实现）。
 * 改成自己按 meta.tab 控制高亮、点击时显式跳转，选中状态只认当前路由的 tab。
 */
function go(name) {
  const t = tabs.find((x) => x.name === name)
  if (!t) return
  if (route.path !== t.to) router.replace(t.to)
}
</script>

<template>
  <div class="student-shell" :class="{ 'has-tabbar': active }">
    <router-view />
    <van-tabbar
      v-if="active"
      :model-value="active"
      :border="false"
      class="tabbar"
      safe-area-inset-bottom
      @change="go"
    >
      <van-tabbar-item v-for="t in tabs" :key="t.name" :name="t.name">
        <template #icon>
          <AppIcon :name="t.icon" :size="22" />
        </template>
        {{ t.label }}
      </van-tabbar-item>
    </van-tabbar>
  </div>
</template>

<style scoped>
/* 手机宽度为主；平板 / 桌面上放宽成一列并加细边，两边露出纸色，看起来像"应用窗口"而不是被拉长的手机页 */
.student-shell {
  max-width: var(--shell-w);
  min-height: 100vh;
  margin: 0 auto;
  background: var(--paper);
}

.student-shell.has-tabbar {
  padding-bottom: calc(56px + env(safe-area-inset-bottom));
}

.tabbar {
  left: 50%;
  max-width: var(--shell-w);
  transform: translateX(-50%);
  border-top: 1px solid var(--rule);
}

.tabbar :deep(.van-tabbar-item__text) {
  margin-top: 2px;
  font-size: 11px;
}

@media (min-width: 720px) {
  .student-shell {
    border-left: 1px solid var(--rule);
    border-right: 1px solid var(--rule);
  }
}
</style>
