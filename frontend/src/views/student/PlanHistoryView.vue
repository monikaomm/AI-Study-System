<script setup>
import { onMounted, ref } from 'vue'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import { monthDayTime } from '@/utils/format'
const plans = ref([])
const loading = ref(true)
const error = ref('')
async function load() {
  loading.value = true
  error.value = ''
  try { plans.value = await http.get('/student/plans') }
  catch (e) { error.value = e.message }
  finally { loading.value = false }
}
onMounted(load)
</script>
<template>
  <MobilePage title="历史学习方案" back="/student/plan">
    <p class="muted small">最近 50 份方案，包含进行中、已完成和已放弃的记录。</p>
    <p v-if="loading" class="muted">加载中…</p>
    <div v-else-if="error" role="alert"><p>{{ error }}</p><button class="btn" @click="load">重试</button></div>
    <p v-else-if="!plans.length" class="empty-note">还没有学习方案。<router-link to="/student/plan">生成第一份方案</router-link></p>
    <ul v-else class="list-sheet">
      <li v-for="p in plans" :key="p.id" class="item">
        <router-link :to="`/student/plan/${p.id}`" class="entry">
          <span class="spread"><strong>{{ p.period }}</strong><span class="tag">{{ p.statusText }}</span></span>
          <span class="goal">{{ p.goal }}</span>
          <span class="muted small">{{ monthDayTime(p.createdAt) }} · 完成 {{ Math.round(Number(p.completionRate)) }}% · 查看详情 →</span>
        </router-link>
      </li>
    </ul>
  </MobilePage>
</template>
<style scoped>
.item { padding: 14px 0; }
.entry { display: grid; gap: 8px; color: var(--ink); }
.goal { overflow-wrap: anywhere; }
</style>
