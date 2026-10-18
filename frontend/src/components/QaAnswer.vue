<script setup>
import { computed } from 'vue'
import { monthDayTime } from '@/utils/format'

// 一条 AI 答疑：学生的问题 + 分步讲解，醒目标注"AI 生成，仅供参考"（UC-S-13 业务规则）；学生端与家长端（只读）共用
const props = defineProps({ qa: { type: Object, required: true } })

const PREFIX = /^（AI 生成，仅供参考）/
const steps = computed(() => (props.qa.aiAnswer || '').replace(PREFIX, '').split('\n').map((s) => s.trim()).filter(Boolean))
</script>

<template>
  <article class="qa">
    <p class="ask"><span class="muted small">问</span>{{ qa.askText }}</p>
    <p v-if="qa.questionStem || qa.kpName" class="ctx muted small">
      <template v-if="qa.questionStem">题目：{{ qa.questionStem }}</template>
      <template v-if="qa.questionStem && qa.kpName"> · </template>
      <template v-if="qa.kpName">知识点：{{ qa.kpName }}</template>
    </p>
    <div v-if="qa.status === 'ANSWERED'" class="answer">
      <p class="notice small"><span class="tag">{{ qa.aiNotice }}</span></p>
      <ol>
        <li v-for="(s, i) in steps" :key="i">{{ s }}</li>
      </ol>
    </div>
    <p v-else class="pending small">AI 还没有回答（当时超时了）。<slot name="retry" /></p>
    <p class="muted small time">{{ monthDayTime(qa.createTime) }}</p>
  </article>
</template>

<style scoped>
.qa {
  padding: 12px 0;
}

.ask {
  display: flex;
  gap: 8px;
  margin: 0 0 4px;
  font-weight: 600;
}

.ask .muted {
  flex-shrink: 0;
  padding-top: 2px;
  font-weight: 400;
}

.ctx {
  margin: 0 0 8px;
}

.answer {
  padding: 8px 12px;
  border-left: 2px solid var(--accent);
  background: var(--paper);
}

.notice {
  margin: 0 0 6px;
}

.answer ol {
  margin: 0;
  padding: 0;
  list-style: none;
  line-height: 1.75;
}

.answer li + li {
  margin-top: 4px;
}

.pending {
  margin: 0;
  color: var(--ink-2);
}

.time {
  margin: 6px 0 0;
}
</style>
