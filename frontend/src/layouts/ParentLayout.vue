<template>
  <div class="parent-shell">
    <router-view :key="$route.fullPath" />
  </div>
</template>

<style scoped>
/* 与学生端同一套规则：手机上占满，平板 / 桌面按 --shell-w 放宽并加细边 */
.parent-shell {
  max-width: var(--shell-w);
  min-height: 100vh;
  margin: 0 auto;
  background: var(--paper);
}

@media (min-width: 720px) {
  .parent-shell {
    border-left: 1px solid var(--rule);
    border-right: 1px solid var(--rule);
  }
}
</style>
