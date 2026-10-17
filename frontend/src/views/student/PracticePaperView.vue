<script setup>
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import AnswerSheet from '@/components/AnswerSheet.vue'
import ResultSheet from '@/components/ResultSheet.vue'
import { batchId } from '@/utils/id'

const route = useRoute()
const paper = ref(null)
const result = ref(null)
const error = ref('')
const submitting = ref(false)
// 同一次作答用同一个批次号：网络中断后重试也不会重复判分（UC-S-02 E3/E4）
const batchNo = batchId()

onMounted(async () => {
  try {
    paper.value = await http.get(`/student/practice/${route.params.id}`)
    if (paper.value.submitted) result.value = paper.value.result
  } catch (e) {
    error.value = e.message
  }
})

async function submit(answers) {
  submitting.value = true
  error.value = ''
  try {
    result.value = await http.post(`/student/practice/${route.params.id}/submit`, { batchNo, answers })
    window.scrollTo({ top: 0 })
  } catch (e) {
    error.value = e.message + '（可以直接再点一次交卷）'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <MobilePage :title="result ? '练习结果' : '练习'" back="/student/practice">
    <p v-if="error" class="empty-note err">{{ error }}</p>
    <template v-if="paper">
      <p class="muted small title">{{ paper.title }}</p>
      <ResultSheet v-if="result" :result="result" />
      <AnswerSheet v-else :questions="paper.questions" :submitting="submitting" @submit="submit" />
      <div v-if="result" class="actions">
        <router-link to="/student/practice" class="btn btn--ghost">再练一组</router-link>
        <router-link to="/student/wrong-book" class="btn btn--ghost">去错题本</router-link>
      </div>
    </template>
  </MobilePage>
</template>

<style scoped>
.title {
  margin: 0 0 10px;
}

.err {
  margin-bottom: 12px;
  color: var(--red);
}

.actions .btn:hover {
  text-decoration: none;
}
</style>
