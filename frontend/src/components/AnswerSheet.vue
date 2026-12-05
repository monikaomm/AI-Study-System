<script setup>
import { computed, reactive, ref } from 'vue'
import { showConfirmDialog } from 'vant'
import AuthImage from '@/components/AuthImage.vue'
import { TYPE_LABEL } from '@/utils/format'

/**
 * 作答页（自主练习与作业共用）。题目不含答案；未作答的题提交前二次确认（UC-S-02 E2）。
 * 提交事件给出 [{questionId, answer, uncertain, costMs}]，批次号由父组件生成并在重试时沿用。
 */
const props = defineProps({
  questions: { type: Array, required: true },
  submitting: { type: Boolean, default: false },
  submitText: { type: String, default: '交卷' },
})
const emit = defineEmits(['submit'])

const startedAt = Date.now()
const state = reactive(Object.fromEntries(props.questions.map((q) => [q.questionId, { answer: '', picked: [], uncertain: false }])))
const rules = ref(false)

/** 选项文字 "A. 5" → 字母 A */
function letterOf(option, index) {
  const m = /^\s*([A-Z])[.．、\s]/.exec(option)
  return m ? m[1] : String.fromCharCode(65 + index)
}

function pick(q, letter) {
  const s = state[q.questionId]
  if (q.type === 'MULTI') {
    s.picked = s.picked.includes(letter) ? s.picked.filter((x) => x !== letter) : [...s.picked, letter].sort()
    s.answer = s.picked.join('')
  } else {
    s.answer = s.answer === letter ? '' : letter
  }
}

function isPicked(q, letter) {
  const s = state[q.questionId]
  return q.type === 'MULTI' ? s.picked.includes(letter) : s.answer === letter
}

const answered = computed(() => props.questions.filter((q) => state[q.questionId].answer.trim()).length)

async function submit() {
  const left = props.questions.length - answered.value
  if (left > 0) {
    try {
      await showConfirmDialog({ title: '还有题没做', message: `还有 ${left} 题未作答，确定提交？`, confirmButtonText: '提交', cancelButtonText: '继续做' })
    } catch {
      return
    }
  }
  const per = Math.round((Date.now() - startedAt) / Math.max(1, props.questions.length))
  emit('submit', props.questions.map((q) => ({
    questionId: q.questionId,
    answer: state[q.questionId].answer.trim() || null,
    uncertain: state[q.questionId].uncertain,
    costMs: per,
  })))
}
</script>

<template>
  <div class="sheet-paper">
    <p class="muted small rules-line">
      共 {{ questions.length }} 题 · 已作答 {{ answered }}
      <button type="button" class="link-btn small" @click="rules = !rules">{{ rules ? '收起' : '判分规则' }}</button>
    </p>
    <p v-if="rules" class="rules small">
      单选全对得分；多选全对满分、只漏选得一半、有错选不得分；填空忽略空格、全角半角和英文大小写；
      主观题给出参考答案，由老师批阅；没作答的题不得分。
    </p>

    <ol class="questions">
      <li v-for="q in questions" :key="q.questionId" class="q">
        <div class="q-head">
          <span class="q-no serif">{{ q.seq }}.</span>
          <span class="tag">{{ TYPE_LABEL[q.type] }}</span>
          <span class="muted small">{{ q.score }} 分</span>
        </div>
        <p class="stem">{{ q.stem }}</p>
        <AuthImage v-if="q.imageUrl" :src="q.imageUrl" :alt="`第 ${q.seq} 题题图`" class="question-image" />

        <div v-if="q.type === 'CHOICE' || q.type === 'MULTI'" class="options">
          <button
            v-for="(opt, i) in q.options || []"
            :key="i"
            type="button"
            class="opt"
            :class="{ on: isPicked(q, letterOf(opt, i)) }"
            :aria-pressed="isPicked(q, letterOf(opt, i))"
            @click="pick(q, letterOf(opt, i))"
          >
            {{ opt }}
          </button>
          <p v-if="q.type === 'MULTI'" class="muted small hint">可多选</p>
        </div>
        <input v-else-if="q.type === 'FILL'" v-model="state[q.questionId].answer" class="input" placeholder="填写答案" maxlength="512" />
        <textarea v-else v-model="state[q.questionId].answer" class="textarea" placeholder="写下你的解答" maxlength="512" />

        <label class="uncertain small">
          <input v-model="state[q.questionId].uncertain" type="checkbox" />
          这题不确定
        </label>
      </li>
    </ol>

    <button class="btn btn--block" type="button" :disabled="submitting" @click="submit">
      {{ submitting ? '提交中…' : submitText }}
    </button>
  </div>
</template>

<style scoped>
.rules-line {
  display: flex;
  justify-content: space-between;
  margin: 0 0 8px;
}

.rules {
  margin: 0 0 12px;
  padding: 10px 12px;
  border-left: 2px solid var(--rule-strong);
  background: var(--paper-sunk);
  color: var(--ink-2);
}

.questions {
  margin: 0 0 20px;
  padding: 0;
  list-style: none;
}

.q {
  padding: 16px 0;
  border-top: 1px solid var(--rule);
}

.q-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.q-no {
  font-size: 18px;
  font-weight: 600;
}

.stem {
  margin: 8px 0 12px;
  font-size: 16px;
  line-height: 1.7;
  white-space: pre-wrap;
}

.options {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

/* 选项：方角细框，选中后墨绿边框 + 淡底，像用笔圈出来 */
.opt {
  padding: 10px 12px;
  border: 1px solid var(--rule-strong);
  border-radius: var(--radius);
  background: var(--sheet);
  color: var(--ink);
  font-size: 15px;
  text-align: left;
  cursor: pointer;
}

.opt.on {
  border-color: var(--accent);
  background: var(--accent-wash);
  box-shadow: inset 0 0 0 1px var(--accent);
}

.hint {
  margin: 0;
}

.uncertain {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-top: 10px;
  color: var(--ink-3);
  cursor: pointer;
}

.uncertain input {
  accent-color: var(--accent);
}
</style>
