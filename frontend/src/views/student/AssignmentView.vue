<script setup>
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import AnswerSheet from '@/components/AnswerSheet.vue'
import ResultSheet from '@/components/ResultSheet.vue'
import { batchId } from '@/utils/id'
import { monthDayTime } from '@/utils/format'

const route = useRoute()
const view = ref(null)
const error = ref('')
const submitting = ref(false)
const batchNo = batchId()

async function load() {
  try {
    view.value = await http.get(`/student/assignments/${route.params.id}`)
  } catch (e) {
    error.value = e.message
  }
}

async function submit(answers) {
  submitting.value = true
  error.value = ''
  try {
    const result = await http.post(`/student/assignments/${route.params.id}/submit`, { batchNo, answers })
    await load()
    view.value = { ...view.value, result }
    window.scrollTo({ top: 0 })
  } catch (e) {
    error.value = e.message
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<template>
  <MobilePage title="作业" back="/student/assignments">
    <p v-if="error" class="empty-note err">{{ error }}</p>
    <template v-if="view">
      <header class="info">
        <h2>{{ view.assignment.title }}</h2>
        <p class="muted small">
          {{ view.assignment.className }} · {{ view.assignment.questionCount }} 题 · 总分 {{ view.assignment.totalScore }} ·
          {{ monthDayTime(view.assignment.deadline) }} 截止
        </p>
        <p class="small status">{{ view.assignment.statusText }}</p>
      </header>

      <ResultSheet v-if="view.result" :result="view.result" />
      <AnswerSheet v-else-if="view.questions.length" :questions="view.questions" :submitting="submitting" submit-text="提交作业" @submit="submit" />
      <p v-else class="empty-note">
        {{ view.assignment.status === 'WITHDRAWN' ? '老师已撤回这份作业，不能再提交。' : '已过截止时间，不能再提交。' }}
      </p>
    </template>
  </MobilePage>
</template>

<style scoped>
.info {
  margin-bottom: 14px;
}

.info h2 {
  font-family: var(--font-serif);
  font-size: 18px;
}

.info p {
  margin: 4px 0 0;
}

.status {
  color: var(--ink-2);
}

.err {
  margin-bottom: 12px;
  color: var(--red);
}
</style>
