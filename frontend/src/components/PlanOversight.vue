<script setup>
import { computed, onMounted, ref } from 'vue'
import { showToast } from 'vant'
import { http } from '@/api/http'
import { beijingNow, monthDayTime } from '@/utils/format'

// 家长学习方案监督（UC-P-06）：只能提醒、向老师提建议，不能改计划（决策 D1）
const props = defineProps({
  studentId: { type: [String, Number], required: true },
  childName: { type: String, default: '孩子' },
})
const base = computed(() => `/parent/children/${props.studentId}`)

// ---- 学习提醒 ----
const TARGETS = [
  { v: 'CHILD', label: '提醒孩子' },
  { v: 'SELF', label: '提醒我自己' },
  { v: 'BOTH', label: '都提醒' },
]
const reminders = ref([])
const form = ref({ remindAt: defaultTime(), target: 'CHILD', content: '' })
const saving = ref(false)
const remindError = ref('')

/** 默认今天 19:00（北京时间），已过 18:30 则明天 19:00 */
function defaultTime() {
  const now = beijingNow()
  const day = now.slice(11) < '18:30' ? now.slice(0, 10) : nextDay(now.slice(0, 10))
  return `${day}T19:00`
}

function nextDay(iso) {
  const [y, m, d] = iso.split('-').map(Number)
  const t = new Date(Date.UTC(y, m - 1, d + 1))
  return t.toISOString().slice(0, 10)
}

async function loadReminders() {
  try {
    reminders.value = await http.get(`${base.value}/reminders`)
  } catch {
    reminders.value = []
  }
}

async function addReminder() {
  remindError.value = ''
  if (!form.value.remindAt) return (remindError.value = '请选择提醒时间')
  if (form.value.remindAt <= beijingNow()) return (remindError.value = '提醒时间已经过去了，请选一个以后的时间')
  if (form.value.content.length > 100) return (remindError.value = '提醒内容不能超过 100 字')
  saving.value = true
  try {
    await http.post(`${base.value}/reminders`, { ...form.value, remindAt: form.value.remindAt + ':00' })
    showToast('提醒已设置，到点会出现在消息中心')
    form.value = { ...form.value, content: '' }
    await loadReminders()
  } catch (e) {
    remindError.value = e.message
  } finally {
    saving.value = false
  }
}

async function cancel(r) {
  try {
    await http.del(`${base.value}/reminders/${r.id}`)
    await loadReminders()
  } catch (e) {
    showToast(e.message)
    loadReminders()
  }
}

// ---- 向老师提建议 ----
const teachers = ref(null)
const teacherId = ref('')
const suggestion = ref('')
const sending = ref(false)
const suggestError = ref('')
const sentSession = ref(null)

async function loadTeachers() {
  try {
    const all = await http.get('/parent/teachers')
    const seen = new Map()
    all.filter((t) => String(t.studentId) === String(props.studentId)).forEach((t) => seen.set(t.teacherId, t))
    teachers.value = [...seen.values()]
    if (teachers.value.length === 1) teacherId.value = teachers.value[0].teacherId
  } catch {
    teachers.value = []
  }
}

async function suggest() {
  suggestError.value = ''
  const content = suggestion.value.trim()
  if (!teacherId.value) return (suggestError.value = '请选择老师')
  if (!content) return (suggestError.value = '请写下你的建议')
  if (content.length > 400) return (suggestError.value = '建议不能超过 400 字')
  sending.value = true
  try {
    const r = await http.post(`${base.value}/plan-suggestions`, { teacherId: teacherId.value, content })
    sentSession.value = r.sessionId
    suggestion.value = ''
    showToast('已发给老师')
  } catch (e) {
    suggestError.value = e.message
  } finally {
    sending.value = false
  }
}

onMounted(() => {
  loadReminders()
  loadTeachers()
})
</script>

<template>
  <section class="block oversight">
    <h2 class="section-title">学习提醒</h2>
    <form class="sheet" novalidate @submit.prevent="addReminder">
      <div class="row2">
        <label class="form-row">
          <span class="label">提醒时间（北京时间）</span>
          <input v-model="form.remindAt" type="datetime-local" class="input" :min="beijingNow()" />
        </label>
        <label class="form-row">
          <span class="label">提醒谁</span>
          <select v-model="form.target" class="select">
            <option v-for="t in TARGETS" :key="t.v" :value="t.v">{{ t.label }}</option>
          </select>
        </label>
      </div>
      <label class="form-row">
        <span class="label">提醒内容（可不填）</span>
        <input v-model="form.content" class="input" maxlength="100" placeholder="该学习了，记得完成今天的学习任务并打卡。" />
      </label>
      <p v-if="remindError" class="err small">{{ remindError }}</p>
      <button class="btn btn--sm" type="submit" :disabled="saving">{{ saving ? '设置中…' : '设置提醒' }}</button>
    </form>
    <ul v-if="reminders.length" class="list-sheet reminders">
      <li v-for="r in reminders" :key="r.id" class="spread rem">
        <span class="stack">
          <span>{{ monthDayTime(r.remindAt) }} · {{ r.target === 'SELF' ? '提醒我' : `提醒${childName}` }}</span>
          <span class="muted small">{{ r.content }}</span>
        </span>
        <button v-if="!r.sent" type="button" class="link-btn small" @click="cancel(r)">撤回</button>
        <span v-else class="muted small">{{ r.target === 'CHILD' ? (r.read ? '已送达 · 孩子已读' : '已送达') : '已送达' }}</span>
      </li>
    </ul>
  </section>

  <section class="block oversight">
    <h2 class="section-title">向老师提建议</h2>
    <p v-if="teachers && !teachers.length" class="empty-note">孩子还没有加入班级，暂时没有任课老师可以联系。</p>
    <form v-else-if="teachers" class="sheet" novalidate @submit.prevent="suggest">
      <label v-if="teachers.length > 1" class="form-row">
        <span class="label">发给</span>
        <select v-model="teacherId" class="select">
          <option value="" disabled>选择老师</option>
          <option v-for="t in teachers" :key="t.teacherId" :value="t.teacherId">{{ t.nickname }}（{{ t.className }}）</option>
        </select>
      </label>
      <p v-else class="muted small to">发给 {{ teachers[0].nickname }}（{{ teachers[0].className }}）</p>
      <textarea v-model="suggestion" class="textarea" maxlength="400" rows="3" placeholder="对孩子的学习计划有什么想法？比如任务量、时间安排（不超过 400 字）" />
      <p class="muted small hint">会自动附上当前方案的完成情况；老师回复后在"老师消息"里查看。</p>
      <p v-if="suggestError" class="err small">{{ suggestError }}</p>
      <div class="send">
        <router-link v-if="sentSession" :to="`/parent/messages/${sentSession}`" class="small">查看对话</router-link>
        <button class="btn btn--sm" type="submit" :disabled="sending">{{ sending ? '发送中…' : '发送建议' }}</button>
      </div>
    </form>
    <p class="muted small rule">家长可以查看和提醒，学习方案由孩子自己调整。</p>
  </section>
</template>

<style scoped>
.oversight {
  margin-top: 22px;
}

.row2 {
  display: grid;
  grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr);
  gap: 10px;
}

.row2 .input,
.row2 .select {
  font-size: 14px;
}

.err {
  margin: 0 0 8px;
  color: var(--red);
}

.reminders {
  margin-top: 10px;
}

.rem {
  gap: 10px;
  padding: 10px 0;
}

.to,
.hint {
  margin: 0 0 8px;
}

.hint {
  margin-top: 6px;
}

.send {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 14px;
}

.rule {
  margin: 10px 0 0;
}
</style>
