<script setup>
import { computed } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import AuthImage from '@/components/AuthImage.vue'
import { TYPE_LABEL } from '@/utils/format'

/**
 * 判分结果：像老师批改过的卷子。错的答案打红叉、红色波浪线；正确答案用墨绿写在旁边；
 * 主观题待批阅时显示参考答案和"待批阅"，不打红叉（还没判，不能算错）。
 */
const props = defineProps({ result: { type: Object, required: true } })

const VERDICT = {
  CORRECT: { text: '正确', mark: 'check', cls: 'ok' },
  PARTIAL: { text: '漏选，得一半分', mark: 'cross', cls: 'bad' },
  WRONG: { text: '错误', mark: 'cross', cls: 'bad' },
  UNANSWERED: { text: '未作答', mark: 'cross', cls: 'bad' },
  PENDING: { text: '待老师批阅', mark: null, cls: 'wait' },
  GRADED: { text: '老师已批阅', mark: null, cls: 'ok' },
  REMOVED: { text: '题目已下架，不计分', mark: null, cls: 'wait' },
}

const summary = computed(() => {
  const r = props.result
  const parts = [`对 ${r.correctCount}`]
  if (r.partialCount) parts.push(`半对 ${r.partialCount}`)
  parts.push(`错 ${r.wrongCount}`)
  if (r.unansweredCount) parts.push(`未答 ${r.unansweredCount}`)
  if (r.pendingCount) parts.push(`待批阅 ${r.pendingCount}`)
  return parts.join(' · ')
})
</script>

<template>
  <div>
    <div class="score sheet">
      <div>
        <span class="big-num">{{ result.score }}</span>
        <span class="muted"> / {{ result.totalScore }} 分</span>
      </div>
      <p class="muted small">{{ summary }}<template v-if="result.pendingCount">（主观题批阅后计入总分）</template></p>
      <p v-if="result.duplicate" class="small notice">已经提交过了，这是第一次提交的结果。</p>
    </div>

    <ol class="items">
      <li v-for="it in result.items" :key="it.questionId" class="item">
        <div class="head">
          <span class="serif no">{{ it.seq }}.</span>
          <span class="tag">{{ TYPE_LABEL[it.type] || '题目' }}</span>
          <span class="verdict" :class="VERDICT[it.verdict]?.cls">
            <AppIcon v-if="VERDICT[it.verdict]?.mark" :name="VERDICT[it.verdict].mark" :size="16" />
            {{ VERDICT[it.verdict]?.text }}
          </span>
          <span class="muted small pts">{{ it.score ?? '—' }} / {{ it.fullScore }}</span>
        </div>
        <p class="stem">{{ it.stem }}</p>
        <AuthImage v-if="it.imageUrl" :src="it.imageUrl" :alt="`第 ${it.seq} 题题图`" class="question-image" />
        <ul v-if="it.options?.length" class="opts muted small">
          <li v-for="(o, i) in it.options" :key="i">{{ o }}</li>
        </ul>
        <p v-if="it.verdict !== 'REMOVED'" class="answers small">
          <span>你的答案：</span>
          <span :class="{ 'red-mark': VERDICT[it.verdict]?.cls === 'bad' && it.yourAnswer }">{{ it.yourAnswer || '（未作答）' }}</span>
          <template v-if="it.verdict !== 'CORRECT'">
            <span class="sep">{{ it.type === 'SUBJECTIVE' ? '参考答案：' : '正确答案：' }}</span>
            <span class="correct">{{ it.correctAnswer }}</span>
          </template>
        </p>
        <details v-if="it.analysis" class="analysis small">
          <summary>解析</summary>
          <p>{{ it.analysis }}</p>
        </details>
        <p v-if="it.wrongQuestionId" class="muted small">已收进错题本</p>
      </li>
    </ol>
  </div>
</template>

<style scoped>
.score p {
  margin: 4px 0 0;
}

.notice {
  color: var(--ink-2);
}

.items {
  margin: 12px 0 0;
  padding: 0;
  list-style: none;
}

.item {
  padding: 14px 0;
  border-bottom: 1px solid var(--rule);
}

.head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.no {
  font-size: 17px;
  font-weight: 600;
}

.verdict {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  font-size: 13px;
}

.verdict.ok {
  color: var(--accent);
}

/* 红笔：错了才用红 */
.verdict.bad {
  color: var(--red);
}

.verdict.wait {
  color: var(--ink-3);
}

.pts {
  margin-left: auto;
}

.stem {
  margin: 8px 0;
  white-space: pre-wrap;
}

.opts {
  margin: 0 0 8px;
  padding-left: 0;
  list-style: none;
}

.answers {
  margin: 0;
}

.sep {
  margin-left: 14px;
}

.analysis {
  margin-top: 8px;
  color: var(--ink-2);
}

.analysis summary {
  color: var(--accent);
  cursor: pointer;
}

.analysis p {
  margin: 6px 0 0;
  padding-left: 10px;
  border-left: 2px solid var(--rule-strong);
}
</style>
