<script setup>
import { computed } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import { ROLE_TOOLS } from '@/config/roleTools'

// 四端共用一张「功能」页：按 role 取对应的入口分组，页面本身不含业务逻辑
const props = defineProps({
  role: { type: String, required: true },
  title: { type: String, default: '功能' },
  lede: { type: String, default: '' },
})

const groups = computed(() => ROLE_TOOLS[props.role] || [])
</script>

<template>
  <div class="page tools">
    <header class="page-head">
      <div>
        <h1 class="serif">{{ title }}</h1>
        <p v-if="lede" class="muted small">{{ lede }}</p>
      </div>
    </header>

    <section v-for="g in groups" :key="g.title" class="group">
      <h2 class="section-title">{{ g.title }}</h2>
      <div class="tiles">
        <router-link v-for="it in g.items" :key="it.to" :to="it.to" class="tile">
          <AppIcon :name="it.icon" :size="22" />
          <span>{{ it.label }}</span>
        </router-link>
      </div>
    </section>
  </div>
</template>

<style scoped>
.tools {
  max-width: 760px;
}

.group + .group {
  margin-top: 24px;
}

.tiles {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}

@media (min-width: 720px) {
  .tiles {
    grid-template-columns: repeat(4, 1fr);
    gap: 12px;
  }
}

.tile {
  display: grid;
  justify-items: center;
  gap: 8px;
  padding: 16px 6px 14px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
  color: var(--ink-2);
  text-decoration: none;
  transition: border-color 0.15s, background-color 0.15s;
}

.tile:hover {
  border-color: var(--accent);
  background: var(--accent-wash);
}

.tile :deep(svg) {
  color: var(--accent);
}

.tile span {
  font-size: 12px;
  line-height: 1.3;
  text-align: center;
}
</style>
