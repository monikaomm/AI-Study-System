<template>
  <div class="parent-shell">
    <router-view :key="$route.fullPath" />
  </div>
</template>

<style scoped>
.parent-shell {
  max-width: 480px;
  min-height: 100vh;
  margin: 0 auto;
}
</style>
