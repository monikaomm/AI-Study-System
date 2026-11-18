<script setup>
import AppIcon from '@/components/AppIcon.vue'

// 学生端「功能」页：把不在底部四项里的入口都收在这里，按学习动线分组。
// 每一格都指向已有页面，不新增假入口。
const GROUPS = [
  {
    title: '学习',
    items: [
      { icon: 'camera', label: '拍照录题', to: '/student/photo' },
      { icon: 'pencil', label: '练习', to: '/student/practice' },
      { icon: 'calendar', label: '学习方案', to: '/student/plan' },
      { icon: 'print', label: '错题打印', to: '/student/wrong-book/print' },
      { icon: 'score', label: '成绩查询', to: '/student/scores' },
      { icon: 'growth', label: '成长档案', to: '/student/growth' },
    ],
  },
  {
    title: '班级与答疑',
    items: [
      { icon: 'school', label: '我的班级', to: '/student/classes' },
      { icon: 'users', label: '班级社区', to: '/student/community' },
      { icon: 'chat', label: 'AI 答疑', to: '/student/qa' },
    ],
  },
  {
    title: '回顾',
    items: [
      { icon: 'chart', label: '学情分析', to: '/student/analysis' },
      { icon: 'notebook', label: '错题回收站', to: '/student/wrong-book/trash' },
    ],
  },
]
</script>

<template>
  <div class="page tools">
    <header class="page-head">
      <div>
        <h1 class="serif">功能</h1>
        <p class="muted small">学习动线之外的入口都在这里。</p>
      </div>
    </header>

    <section v-for="g in GROUPS" :key="g.title" class="group">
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
