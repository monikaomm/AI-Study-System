<script setup>
import { onMounted, ref } from 'vue'
import { showToast } from 'vant'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'

// UC-C-07：学生决定家长能看哪几部分学情；默认全部开放，可对某位家长单独设置
const view = ref(null)
const error = ref('')
const saving = ref(false)
const ITEMS = [
  { k: 'wrong', label: '错题本', note: '错题、我的答案与错因' },
  { k: 'report', label: '学情报告', note: '弱项分析与每周周报' },
  { k: 'plan', label: '学习方案', note: '每周方案与打卡情况' },
  { k: 'qa', label: '答疑记录', note: '向 AI 提的问题与讲解' },
]

async function load() {
  try {
    view.value = await http.get('/student/privacy')
  } catch (e) {
    error.value = e.message
  }
}

async function save(fn) {
  saving.value = true
  try {
    view.value = await fn()
  } catch (e) {
    showToast(e.message)
  } finally {
    saving.value = false
  }
}

function toggleDefault(k) {
  const scope = { ...view.value.defaultScope, [k]: !view.value.defaultScope[k] }
  save(() => http.put('/student/privacy/default', scope))
}

function toggleParent(p, k) {
  const scope = { ...p.scope, [k]: !p.scope[k] }
  save(() => http.put(`/student/privacy/parents/${p.bindingId}`, { followDefault: false, scope }))
}

function setFollow(p, follow) {
  save(() => http.put(`/student/privacy/parents/${p.bindingId}`, follow ? { followDefault: true } : { followDefault: false, scope: p.scope }))
}

onMounted(load)
</script>

<template>
  <MobilePage title="家长能看哪些学情" back="/student/account">
    <p class="muted small intro">关掉的部分，家长打开时会看到“孩子没有开放这部分”。老师看到的学情不受这里影响。</p>
    <p v-if="error" class="empty-note">{{ error }}</p>
    <template v-else-if="view">
      <h2 class="section-title">默认设置</h2>
      <ul class="list-sheet block">
        <li v-for="i in ITEMS" :key="i.k" class="row">
          <span class="stack"><span>{{ i.label }}</span><span class="muted small">{{ i.note }}</span></span>
          <button type="button" role="switch" class="switch" :aria-checked="view.defaultScope[i.k]" :aria-label="i.label"
            :class="{ on: view.defaultScope[i.k] }" :disabled="saving" @click="toggleDefault(i.k)">
            {{ view.defaultScope[i.k] ? '开放' : '不开放' }}
          </button>
        </li>
      </ul>

      <h2 class="section-title">每位家长</h2>
      <p v-if="!view.parents.length" class="empty-note">还没有绑定家长。家长发起绑定、你确认后，可以在这里单独设置。</p>
      <section v-for="p in view.parents" :key="p.bindingId" class="sheet parent">
        <div class="spread head">
          <span><b>{{ p.parentNickname || '家长' }}</b><span v-if="p.relation" class="muted small"> · {{ p.relation }}</span></span>
          <span class="follow small">
            <button type="button" :class="{ on: p.followDefault }" :disabled="saving" @click="setFollow(p, true)">跟随默认</button>
            <button type="button" :class="{ on: !p.followDefault }" :disabled="saving" @click="setFollow(p, false)">单独设置</button>
          </span>
        </div>
        <ul class="items">
          <li v-for="i in ITEMS" :key="i.k" class="row">
            <span>{{ i.label }}</span>
            <button v-if="!p.followDefault" type="button" role="switch" class="switch" :aria-checked="p.scope[i.k]" :aria-label="i.label"
              :class="{ on: p.scope[i.k] }" :disabled="saving" @click="toggleParent(p, i.k)">
              {{ p.scope[i.k] ? '开放' : '不开放' }}
            </button>
            <span v-else class="small" :class="p.scope[i.k] ? 'muted' : 'off'">{{ p.scope[i.k] ? '开放' : '不开放' }}</span>
          </li>
        </ul>
      </section>
      <p class="muted small">收紧某位家长能看的范围时，会给这位家长发一条消息。</p>
    </template>
  </MobilePage>
</template>

<style scoped>
.intro {
  margin: 0 0 14px;
}

.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 52px;
  padding: 6px 0;
}

/* 开关：方角细框，开放时墨绿底，不做圆形拨钮 */
.switch {
  flex-shrink: 0;
  min-width: 64px;
  height: 30px;
  padding: 0 10px;
  border: 1px solid var(--rule-strong);
  border-radius: var(--radius);
  background: var(--sheet);
  color: var(--ink-3);
  font-size: 13px;
  cursor: pointer;
  transition: color var(--dur) var(--ease), border-color var(--dur) var(--ease), background-color var(--dur) var(--ease);
}

.switch.on {
  border-color: var(--accent);
  background: var(--accent-wash);
  color: var(--accent);
}

.parent {
  margin-bottom: 12px;
}

.head {
  padding-bottom: 8px;
  border-bottom: 1px solid var(--rule);
}

.follow {
  display: flex;
}

.follow button {
  height: 28px;
  padding: 0 10px;
  border: 1px solid var(--rule-strong);
  background: var(--sheet);
  color: var(--ink-2);
  cursor: pointer;
  transition: color var(--dur) var(--ease), border-color var(--dur) var(--ease), background-color var(--dur) var(--ease);
}

.follow button:first-child {
  border-radius: var(--radius) 0 0 var(--radius);
}

.follow button:last-child {
  border-left: 0;
  border-radius: 0 var(--radius) var(--radius) 0;
}

.follow button.on {
  border-color: var(--accent);
  background: var(--accent-wash);
  color: var(--accent);
}

.items {
  margin: 0;
  padding: 0;
  list-style: none;
}

.items .row {
  min-height: 42px;
}

.items li + li {
  border-top: 1px solid var(--rule);
}

.off {
  color: var(--ink-2);
}
</style>
