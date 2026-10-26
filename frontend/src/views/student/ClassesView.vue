<script setup>
import { computed, onMounted, ref } from 'vue'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import { monthDay } from '@/utils/format'

const code = ref('')
const joining = ref(false)
const error = ref('')
const result = ref(null) // {className, status, message}
const classes = ref(null)
const loadError = ref('')

const members = computed(() => (classes.value || []).filter((c) => c.status === 'MEMBER'))
const requests = computed(() => (classes.value || []).filter((c) => c.status !== 'MEMBER'))

async function load() {
  try {
    classes.value = await http.get('/student/classes')
  } catch (e) {
    loadError.value = e.message
  }
}

function onInput(e) {
  // 邀请码只有字母和数字，统一显示大写，免得分不清 0 / O
  code.value = e.target.value.replace(/[^A-Za-z0-9]/g, '').slice(0, 6).toUpperCase()
  e.target.value = code.value
  error.value = ''
}

async function join() {
  result.value = null
  if (!/^[A-Za-z0-9]{6}$/.test(code.value)) {
    error.value = '邀请码是 6 位字母或数字'
    return
  }
  joining.value = true
  try {
    result.value = await http.post('/student/classes/join', { inviteCode: code.value })
    code.value = ''
    load()
  } catch (e) {
    error.value = e.message
  } finally {
    joining.value = false
  }
}

onMounted(load)
</script>

<template>
  <MobilePage title="我的班级">
    <section class="block">
      <h2 class="section-title">加入班级</h2>
      <form class="sheet" novalidate @submit.prevent="join">
        <label class="form-row">
          <span class="label">老师给的 6 位邀请码</span>
          <input
            :value="code"
            class="input code"
            type="text"
            inputmode="latin"
            autocapitalize="characters"
            autocomplete="off"
            spellcheck="false"
            maxlength="6"
            placeholder="如 A1B2C3"
            @input="onInput"
          />
        </label>
        <p v-if="error" class="error small" role="alert">{{ error }}</p>
        <button class="btn btn--block" type="submit" :disabled="joining">{{ joining ? '提交中…' : '申请加入' }}</button>
      </form>

      <div v-if="result" class="result sheet" role="status">
        <p>
          <b>{{ result.className }}</b>
          <span class="tag" :class="{ 'tag--accent': result.status === 'MEMBER' }">{{ result.status === 'MEMBER' ? '已在班级' : '等老师确认' }}</span>
        </p>
        <p class="muted small">
          {{ result.status === 'MEMBER' ? '你已经是这个班的成员，老师布置的作业会出现在“我的作业”里。' : '申请已提交。老师确认后，你就能收到这个班布置的作业。' }}
        </p>
      </div>
    </section>

    <p v-if="loadError" class="empty-note">{{ loadError }}</p>
    <template v-else-if="classes">
      <section class="block">
        <h2 class="section-title">已加入</h2>
        <p v-if="!members.length" class="empty-note">还没有加入任何班级。向老师要邀请码，填在上面就能申请。</p>
        <ul v-else class="list-sheet">
          <li v-for="c in members" :key="c.clazzId" class="row">
            <span class="stack">
              <span>{{ c.name }}</span>
              <span class="muted small">{{ [c.grade, c.teacherName].filter(Boolean).join(' · ') || '—' }}</span>
            </span>
            <span class="muted small date">{{ monthDay(c.joinedAt) }}加入</span>
          </li>
        </ul>
        <router-link v-if="members.length" class="small to-hw" to="/student/assignments">去看老师布置的作业</router-link>
        <router-link v-if="members.length" class="small to-hw" to="/student/community">去班级社区聊聊</router-link>
      </section>

      <section v-if="requests.length" class="block">
        <h2 class="section-title">申请记录</h2>
        <ul class="list-sheet">
          <li v-for="c in requests" :key="c.clazzId" class="row">
            <span class="stack">
              <span>{{ c.name }}</span>
              <span class="muted small">
                {{ [c.teacherName, monthDay(c.applyAt) + '申请'].filter(Boolean).join(' · ') }}
              </span>
              <span v-if="c.status === 'REJECTED'" class="small reason">
                未通过{{ c.reason ? '：' + c.reason : '' }}
              </span>
            </span>
            <span class="tag" :class="{ 'tag--red': c.status === 'REJECTED' }">{{ c.status === 'PENDING' ? '等老师确认' : '未通过' }}</span>
          </li>
        </ul>
        <p v-if="requests.some((c) => c.status === 'REJECTED')" class="muted small hint">没通过的可以和老师确认后，用邀请码重新申请。</p>
      </section>
    </template>
  </MobilePage>
</template>

<style scoped>
.code {
  font-family: var(--font-serif);
  font-size: 22px;
  letter-spacing: 6px;
  text-transform: uppercase;
}

.code::placeholder {
  font-family: var(--font-sans);
  font-size: 15px;
  letter-spacing: 0;
  color: #B4B0A6;
}

.error {
  margin: -6px 0 12px;
  color: var(--red);
}

.result {
  margin-top: 12px;
}

.result p {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0 0 4px;
}

.row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
}

.row .stack {
  flex: 1;
}

.date {
  flex-shrink: 0;
}

.reason {
  color: var(--ink-2);
}

.to-hw {
  display: inline-block;
  margin-top: 8px;
}

.hint {
  margin: 8px 0 0;
}
</style>
