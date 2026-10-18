<script setup>
import { computed, onMounted, ref } from 'vue'
import { showToast } from 'vant'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'

// UC-S-14 学习数据与成长档案：连续学习天数、最近 30 天、周 / 月统计、累计
const g = ref(null)
const view = ref('weekly')
const WEEK = ['一', '二', '三', '四', '五', '六', '日']

const series = computed(() => (g.value ? g.value[view.value] : []))
const maxAnswered = computed(() => Math.max(1, ...series.value.map((p) => p.answered)))
// 日历按周一对齐：第一格前补空位
const leading = computed(() => {
  if (!g.value) return 0
  const d = new Date(g.value.calendar[0].date + 'T00:00:00')
  return (d.getDay() + 6) % 7
})

function dayNum(s) {
  return Number(s.slice(8, 10))
}

onMounted(async () => {
  try {
    g.value = await http.get('/student/growth')
  } catch (e) {
    showToast(e.message)
  }
})
</script>

<template>
  <MobilePage title="成长档案">
    <template v-if="g">
      <section class="sheet streak block">
        <div class="main">
          <span class="big-num">{{ g.currentStreak }}</span>
          <span class="muted small">天连续学习</span>
        </div>
        <p class="small note">
          <template v-if="g.activeToday">今天已经学过了，明天继续。</template>
          <template v-else-if="g.currentStreak">今天还没学，做一道题或打个卡就能接上。</template>
          <template v-else>今天开始，做一道题就算第一天。</template>
        </p>
        <p class="muted small">最长连续 {{ g.longestStreak }} 天 · 累计学习 {{ g.activeDays }} 天</p>
      </section>

      <section class="block">
        <h2 class="section-title">最近 30 天</h2>
        <div class="cal">
          <span v-for="w in WEEK" :key="w" class="wk muted small">{{ w }}</span>
          <span v-for="n in leading" :key="'pad' + n" class="cell pad" />
          <span v-for="d in g.calendar" :key="d.date" class="cell" :class="{ on: d.active, today: d.date === g.today }"
            :title="d.date + (d.active ? ' 学习过' : '')">{{ dayNum(d.date) }}</span>
        </div>
        <p class="muted small">做题、打卡、拍照录错题、问 AI，任一项都算当天学习过。</p>
      </section>

      <section class="block">
        <h2 class="section-title">
          {{ view === 'weekly' ? '每周' : '每月' }}
          <span class="more switch">
            <button type="button" class="link-btn" :class="{ off: view !== 'weekly' }" @click="view = 'weekly'">周</button>
            <button type="button" class="link-btn" :class="{ off: view !== 'monthly' }" @click="view = 'monthly'">月</button>
          </span>
        </h2>
        <ul class="list-sheet stats">
          <li v-for="p in [...series].reverse()" :key="p.label" class="stat">
            <span class="label small">{{ p.label }}</span>
            <span class="bar-wrap"><span class="bar"><i :style="{ width: (p.answered / maxAnswered) * 100 + '%' }" /></span></span>
            <span class="nums small">
              <span class="num">{{ p.answered }}</span> 题
              <span class="muted">· 正确率 {{ p.correctRate == null ? '—' : Math.round(p.correctRate) + '%' }}</span>
              <span class="muted">· 新错 {{ p.newWrong }} · 掌握 {{ p.mastered }} · 打卡 {{ p.checkins }}</span>
            </span>
          </li>
        </ul>
        <router-link to="/student/analysis" class="small report-link">看完整的周 / 月学情报告</router-link>
      </section>

      <section class="block">
        <h2 class="section-title">累计</h2>
        <div class="totals sheet">
          <div><span class="big-num">{{ g.totals.answered }}</span><span class="muted small">道题（正确率 {{ g.totals.correctRate == null ? '—' : Math.round(g.totals.correctRate) + '%' }}）</span></div>
          <div><span class="big-num">{{ g.totals.papers }}</span><span class="muted small">份练习 / 作业</span></div>
          <div><span class="big-num">{{ g.totals.wrongCollected }}</span><span class="muted small">道错题，已掌握 {{ g.totals.mastered }}</span></div>
          <div><span class="big-num">{{ g.totals.checkins }}</span><span class="muted small">次打卡 · 问 AI {{ g.totals.questionsAsked }} 次</span></div>
        </div>
      </section>
    </template>
  </MobilePage>
</template>

<style scoped>
.streak .main {
  display: flex;
  align-items: baseline;
  gap: 8px;
}

.streak .big-num {
  font-size: 40px;
  color: var(--accent);
}

.streak p {
  margin: 4px 0 0;
}

.note {
  color: var(--ink-2);
}

/* 日历：方格本的小格子，学习过的格子是墨绿底 */
.cal {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 4px;
  margin-bottom: 8px;
}

.wk {
  text-align: center;
}

.cell {
  display: grid;
  place-items: center;
  height: 34px;
  border: 1px solid var(--rule);
  border-radius: 2px;
  background: var(--sheet);
  color: var(--ink-3);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.cell.pad {
  border: 0;
  background: none;
}

.cell.on {
  border-color: var(--accent);
  background: var(--accent-wash);
  color: var(--accent);
  font-weight: 600;
}

.cell.today {
  outline: 1.5px solid var(--ink);
  outline-offset: -1.5px;
}

.switch {
  display: flex;
  gap: 10px;
}

.switch .off {
  color: var(--ink-3);
}

.stat {
  display: grid;
  grid-template-columns: 64px 1fr;
  gap: 2px 10px;
  align-items: center;
  padding: 8px 0;
}

.label {
  color: var(--ink-2);
}

.bar-wrap .bar {
  display: block;
  height: 6px;
}

.nums {
  grid-column: 1 / -1;
}

.report-link {
  display: inline-block;
  margin-top: 8px;
}

.totals {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.totals > div {
  display: flex;
  flex-direction: column;
}
</style>
