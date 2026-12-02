<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const tabs = [
  { name: 'children', to: '/parent', label: '孩子', icon: 'users' },
  { name: 'messages', to: '/parent/messages', label: '消息', icon: 'chat' },
  { name: 'tools', to: '/parent/tools', label: '功能', icon: 'grid' },
  { name: 'me', to: '/parent/account', label: '我的', icon: 'user' },
]

const active = computed(() => route.meta.tab)

function go(name) {
  const t = tabs.find((x) => x.name === name)
  if (!t) return
  if (route.path !== t.to) router.replace(t.to)
}

function logout() {
  auth.clear()
  router.replace('/login')
}
</script>

<template>
  <div class="parent-shell" :class="{ 'has-tabbar': active }">
    <aside class="side">
      <div class="brand serif">错题本<span class="muted">家长</span></div>
      <nav v-slide>
        <router-link
          v-for="t in tabs"
          :key="t.name"
          :to="t.to"
          class="nav"
          :class="{ on: active === t.name }"
        >
          <AppIcon :name="t.icon" :size="18" />
          {{ t.label }}
        </router-link>
      </nav>
      <div class="me">
        <span class="me-name">{{ auth.user?.nickname || '我的' }}</span>
        <button class="link-btn small" type="button" @click="logout">退出</button>
      </div>
    </aside>

    <main class="content">
      <router-view v-slot="{ Component, route: r }">
        <Transition name="page" mode="out-in">
          <div :key="r.fullPath" class="route-page"><component :is="Component" /></div>
        </Transition>
      </router-view>
    </main>

    <van-tabbar
      v-if="active"
      :model-value="active"
      :border="false"
      class="tabbar"
      v-slide="{ selector: '.van-tabbar-item--active', inset: 6 }"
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
/* 与学生端同一套规则：手机占满，桌面左栏导航 + 放宽正文 */
.parent-shell {
  max-width: var(--shell-w);
  min-height: 100vh;
  margin: 0 auto;
  background: var(--paper);
}

.parent-shell.has-tabbar {
  padding-bottom: calc(62px + env(safe-area-inset-bottom));
}

.side {
  display: none;
}

.tabbar {
  left: 50%;
  max-width: var(--shell-w);
  transform: translateX(-50%);
  border-top: 1px solid var(--rule);
  /*
   * Vant 自己的样式是后加载的，写在 tokens.css :root 里的覆盖会被它盖掉，
   * 所以这几个变量要放在带作用域的类上（特异性更高）才会生效：
   * 高度、以及"选中项不要自己铺底色"（底色交给 v-slide 的滑动块）。
   */
  height: 56px;
  --van-tabbar-height: 56px;
  --van-tabbar-item-active-background: transparent;
}

.tabbar :deep(.van-tabbar-item__text) {
  margin-top: 2px;
  font-size: 11px;
}

@media (min-width: 900px) {
  /* 和教师端 .console 一致：侧栏固定 200px，正文铺满剩余宽度，不再居中限宽 */
  .parent-shell {
    display: grid;
    grid-template-columns: 200px minmax(0, 1fr);
    min-height: 100vh;
    max-width: none;
    margin: 0;
    padding: 0;
    border: 0;
    background: var(--paper);
  }

  .parent-shell.has-tabbar {
    padding-bottom: 0;
  }

  .side {
    position: sticky;
    top: 0;
    display: flex;
    flex-direction: column;
    height: 100vh;
    padding: 22px 14px;
    border-right: 1px solid var(--rule);
    background: var(--sheet);
  }

  .brand {
    padding: 0 6px 18px;
    font-size: 17px;
  }

  .brand .muted {
    margin-left: 6px;
    font-size: 12px;
  }

  nav {
    display: grid;
    gap: 2px;
  }

  .nav {
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 9px 10px;
    border-radius: var(--radius);
    color: var(--ink-2);
    font-size: 14px;
    text-decoration: none;
  }

  .nav {
    transition: color var(--dur) var(--ease), background-color var(--dur) var(--ease);
  }

  .nav.on {
    color: var(--accent);
    font-weight: 600;
  }

  .me {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    margin-top: auto;
    padding-top: 14px;
    border-top: 1px solid var(--rule);
  }

  .me-name {
    font-size: 13px;
    font-weight: 600;
    color: var(--ink);
    text-decoration: none;
  }

  .content {
    min-width: 0;
    /*
     * 铺到 1240 为止，再宽列表和指标卡会被拉散。
     * 注意不要在这里写 margin: auto —— grid 项上的 auto 外边距会吃掉自由空间，
     * 结果整列收缩到内容宽度（就是内容只剩 500 多像素的原因）。
     */
    max-width: 1240px;
    padding: 26px 36px 48px;
  }

  /* 页面自带 gutter，桌面端由 .content 统一控制左右留白 */
  .content :deep(.page),
  .content :deep(.home) {
    max-width: none;
    padding-left: 0;
    padding-right: 0;
  }

  .tabbar {
    display: none;
  }
}
</style>
