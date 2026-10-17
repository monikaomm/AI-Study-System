<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import AnswerSheet from '@/components/AnswerSheet.vue'
import ResultSheet from '@/components/ResultSheet.vue'
import { batchId } from '@/utils/id'
import { MASTERY_LABEL, mastery } from '@/utils/format'

const route = useRoute()
const paper = ref(null)
const result = ref(null)
const error = ref('')
const submitting = ref(false)
// 同一次作答用同一个批次号：网络中断后重试也不会重复判分（UC-S-02 E3/E4）
const batchNo = batchId()

// 从错题详情进来（?wrong=错题 id&mode=redo|similar）：返回错题，交卷后显示这道错题掌握度的变化
const wrongId = computed(() => route.query.wrong || null)
const mode = computed(() => route.query.mode)
const back = computed(() => (wrongId.value ? `/student/wrong-book/${wrongId.value}` : '/student/practice'))
const masteryBefore = ref(null)
const masteryAfter = ref(null)

async function wrongMastery() {
  try {
    return await http.get(`/student/wrong-questions/${wrongId.value}`)
  } catch {
    return null
  }
}

onMounted(async () => {
  try {
    paper.value = await http.get(`/student/practice/${route.params.id}`)
    if (paper.value.submitted) result.value = paper.value.result
    if (wrongId.value && mode.value === 'redo' && !result.value) masteryBefore.value = await wrongMastery()
  } catch (e) {
    error.value = e.message
  }
})

async function submit(answers) {
  submitting.value = true
  error.value = ''
  try {
    result.value = await http.post(`/student/practice/${route.params.id}/submit`, { batchNo, answers })
    if (wrongId.value && mode.value === 'redo') masteryAfter.value = await wrongMastery()
    window.scrollTo({ top: 0 })
  } catch (e) {
    error.value = e.message + '（可以直接再点一次交卷）'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <MobilePage :title="result ? '练习结果' : '练习'" :back="back">
    <p v-if="error" class="empty-note err">{{ error }}</p>
    <template v-if="paper">
      <p class="muted small title">{{ paper.title }}</p>
      <p v-if="masteryBefore && masteryAfter" class="sheet change">
        这道错题的掌握度
        <span class="num">{{ mastery(masteryBefore.mastery) }}</span> → <b class="num" :class="{ down: Number(masteryAfter.mastery) < Number(masteryBefore.mastery) }">{{ mastery(masteryAfter.mastery) }}</b>
        （{{ MASTERY_LABEL[masteryAfter.masteryStatus] }}<template v-if="masteryAfter.repeatCount > masteryBefore.repeatCount">，答错次数 {{ masteryAfter.repeatCount }}</template>）
      </p>
      <ResultSheet v-if="result" :result="result" />
      <AnswerSheet v-else :questions="paper.questions" :submitting="submitting" @submit="submit" />
      <div v-if="result && wrongId" class="actions">
        <router-link :to="back" class="btn btn--ghost">回到这道错题</router-link>
        <router-link to="/student/wrong-book" class="btn btn--ghost">去错题本</router-link>
      </div>
      <div v-else-if="result" class="actions">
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

.change {
  margin: 0 0 12px;
  font-size: 14px;
}

.change b {
  color: var(--accent);
}

.change b.down {
  color: var(--red);
}

.actions .btn:hover {
  text-decoration: none;
}
</style>
