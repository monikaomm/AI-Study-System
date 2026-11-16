<script setup>
import { ref } from 'vue'
import { showToast } from 'vant'
import { http } from '@/api/http'
import QaAnswer from '@/components/QaAnswer.vue'

// 向 AI 提问（UC-S-13）：错题详情、答疑页共用。target 为 { wrongQuestionId } / { questionId } / { kpId }
const props = defineProps({
  target: { type: Object, required: true },
  initialText: { type: String, default: '' },
  placeholder: { type: String, default: '哪一步没想明白？写下你的问题（不超过 500 字）' },
})
const emit = defineEmits(['answered'])

const text = ref(props.initialText)
const asking = ref(false)
const error = ref('')
const result = ref(null)
const pendingId = ref(null) // 超时后可重发的记录（E2）

async function ask() {
  error.value = ''
  const askText = text.value.trim()
  if (!askText) return (error.value = '请输入你的问题')
  if (askText.length > 500) return (error.value = '提问不能超过 500 字')
  asking.value = true
  try {
    result.value = await http.post('/student/qa', { askText, ...props.target })
    pendingId.value = null
    text.value = ''
    emit('answered', result.value)
  } catch (e) {
    if (e.code === 'AI_TIMEOUT') pendingId.value = e.data?.qaId ?? null
    if (e.code === 'TOO_FREQUENT') showToast(e.message)
    error.value = e.message
  } finally {
    asking.value = false
  }
}

async function retry() {
  error.value = ''
  asking.value = true
  try {
    result.value = await http.post(`/student/qa/${pendingId.value}/retry`)
    pendingId.value = null
    emit('answered', result.value)
  } catch (e) {
    error.value = e.message
  } finally {
    asking.value = false
  }
}
</script>

<template>
  <div class="ask-ai">
    <form novalidate @submit.prevent="ask">
      <textarea v-model="text" class="textarea" maxlength="500" rows="3" :placeholder="placeholder" />
      <div class="spread">
        <span class="small" :class="error ? 'err' : 'muted'" role="status">{{ error || `${text.length} / 500` }}</span>
        <span class="btns">
          <button v-if="pendingId" type="button" class="btn btn--ghost btn--sm" :disabled="asking" @click="retry">重发</button>
          <button class="btn btn--sm" type="submit" :disabled="asking">{{ asking ? 'AI 思考中…' : '问 AI' }}</button>
        </span>
      </div>
    </form>
    <QaAnswer v-if="result" :qa="result" class="result" />
  </div>
</template>

<style scoped>
form {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.btns {
  display: flex;
  gap: 8px;
}

.err {
  color: var(--red);
}

.result {
  margin-top: 4px;
}
</style>
