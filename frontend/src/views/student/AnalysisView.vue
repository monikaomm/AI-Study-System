<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import { mastery } from '@/utils/format'

const period = ref('ALL')
const data = ref(null)
const error = ref('')
const PERIODS = [
  { k: 'ALL', label: '全部' },
  { k: 'MONTH', label: '本月' },
  { k: 'WEEK', label: '本周' },
]

const others = computed(() => (data.value?.knowledgePoints || []).filter((k) => !k.weak))

async function load() {
  error.value = ''
  try {
    data.value = await http.get('/student/analysis/weakness', { period: period.value, top: 20 })
  } catch (e) {
    error.value = e.message
  }
}

function pct(v) {
  return v == null ? '没做过' : Math.round(v * 100) + '%'
}

watch(period, load)
onMounted(load)
</script>

<template>
  <MobilePage title="弱项分析" back="/student">
    <div v-ink class="seg">
      <button v-for="p in PERIODS" :key="p.k" type="button" :class="{ on: period === p.k }" @click="period = p.k">{{ p.label }}</button>
    </div>

    <p v-if="error" class="empty-note">{{ error }}</p>
    <template v-else-if="data">
      <div class="nums sheet">
        <div><span class="big-num">{{ data.wrongTotal }}</span><span class="muted small">新增错题</span></div>
        <div><span class="big-num">{{ data.errorTotal }}</span><span class="muted small">答错次数</span></div>
        <div><span class="big-num">{{ data.answeredTotal }}</span><span class="muted small">作答</span></div>
        <div><span class="big-num">{{ data.correctRate == null ? '—' : Math.round(data.correctRate) }}</span><span class="muted small">正确率 %</span></div>
      </div>
      <p v-if="data.message" class="note small">{{ data.message }}</p>

      <section class="block">
        <h2 class="section-title">薄弱知识点</h2>
        <p v-if="!data.weakPoints.length" class="empty-note">
          {{ data.hasData ? '这段时间没有需要重点巩固的薄弱知识点。' : '这段时间没有做题记录。' }}
        </p>
        <ul v-else class="list-sheet">
          <li v-for="k in data.weakPoints" :key="k.kpId" class="kp">
            <div class="spread">
              <span class="stack">
                <span class="name">{{ k.kpName }}</span>
                <span class="muted small">{{ k.subjectName }} · {{ k.chapter }}</span>
              </span>
              <span class="m serif" :class="{ low: k.mastery < 0.4 }">{{ mastery(k.mastery) }}</span>
            </div>
            <div class="bar"><i :style="{ width: k.mastery * 100 + '%' }" /></div>
            <p class="muted small facts">累计错 {{ k.errorCount }} 次 · {{ k.wrongQuestionCount }} 道错题 · 作答正确率 {{ pct(k.accuracy) }}</p>
            <p class="small tip">{{ k.suggestion }}</p>
          </li>
        </ul>
        <details class="how small">
          <summary>掌握度怎么算</summary>
          <p>
            掌握度 = 0.5 × 作答正确率 + 0.5 × 3 ÷ (3 + 按时间衰减后的错误次数)。一次错误过 14 天权重减半；
            周期内同一知识点答错至少 3 次且掌握度低于 0.6 算弱项，最近连续答对 3 次解除弱项。
            新增错题按录入时间计数，答错次数按每次作答时间计数；没有作答流水的历史录入按首次录入时间计算。
          </p>
        </details>
      </section>

      <section v-if="others.length" class="block">
        <h2 class="section-title">其他学习过的知识点</h2>
        <ul class="list-sheet">
          <li v-for="k in others" :key="k.kpId" class="kp compact spread">
            <span class="stack">
              <span>{{ k.kpName }}</span>
              <span class="muted small">累计错 {{ k.errorCount }} 次 · 正确率 {{ pct(k.accuracy) }}</span>
            </span>
            <span class="serif m">{{ mastery(k.mastery) }}</span>
          </li>
        </ul>
      </section>

      <router-link v-if="data.weakPoints.length" class="btn btn--block go" :to="{ path: '/student/plan', query: { new: 1 } }">
        按这些弱项生成本周方案
      </router-link>
    </template>
  </MobilePage>
</template>

<style scoped>
.nums {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  margin-bottom: 10px;
  text-align: center;
}

/* 宽屏：四个指标排成一行（窄屏两列各堆两个，看着像错位） */
@media (min-width: 720px) {
  .nums {
    grid-template-columns: repeat(4, 1fr);
  }
}

.nums > div {
  display: flex;
  flex-direction: column;
}

.nums > div + div {
  border-left: 1px solid var(--rule);
}

.note {
  margin: 0 0 16px;
  color: var(--ink-2);
}

.kp {
  padding: 12px 0;
}

.kp.compact {
  padding: 10px 0;
}

.name {
  font-size: 16px;
}

.m {
  font-size: 22px;
  font-variant-numeric: tabular-nums;
}

.m.low {
  color: var(--red);
}

.kp .bar {
  margin: 8px 0 6px;
}

.facts,
.tip {
  margin: 0;
}

.tip {
  margin-top: 2px;
  color: var(--ink-2);
}

.how {
  margin-top: 10px;
  color: var(--ink-2);
}

.how summary {
  color: var(--accent);
  cursor: pointer;
}

.how p {
  margin: 6px 0 0;
  padding-left: 10px;
  border-left: 2px solid var(--rule-strong);
}

.go:hover {
  text-decoration: none;
}
</style>
