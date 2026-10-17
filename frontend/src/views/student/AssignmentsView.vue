<script setup>
import { onMounted, ref } from 'vue'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import { monthDayTime, dueSoon } from '@/utils/format'

const items = ref(null)
const error = ref('')

onMounted(async () => {
  try {
    items.value = await http.get('/student/assignments')
  } catch (e) {
    error.value = e.message
  }
})
</script>

<template>
  <MobilePage title="我的作业" back="/student">
    <template #right><router-link to="/student/classes">我的班级</router-link></template>
    <p v-if="error" class="empty-note">{{ error }}</p>
    <div v-else-if="items && !items.length" class="empty-note">
      <p>还没有老师布置的作业。加入班级后，老师布置的作业会出现在这里。</p>
      <router-link to="/student/classes">输入邀请码加入班级</router-link>
    </div>
    <ul v-else-if="items" class="list-sheet">
      <li v-for="a in items" :key="a.paperId">
        <router-link :to="`/student/assignments/${a.paperId}`" class="row">
          <span class="stack">
            <span>{{ a.title }}</span>
            <span class="muted small">{{ a.className }} · {{ a.questionCount }} 题 · {{ monthDayTime(a.deadline) }} 截止</span>
          </span>
          <span class="state small" :class="{ due: a.status === 'TODO' && dueSoon(a.deadline) }">
            <template v-if="a.score != null">{{ a.score }} 分</template>
            <template v-else>{{ a.statusText }}</template>
          </span>
        </router-link>
      </li>
    </ul>
  </MobilePage>
</template>

<style scoped>
.row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
  color: var(--ink);
}

.row:hover {
  text-decoration: none;
}

.state {
  flex-shrink: 0;
  color: var(--ink-2);
}

.due {
  color: var(--red);
}
</style>
