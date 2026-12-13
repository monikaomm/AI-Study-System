<script setup>
import { computed, onMounted, ref } from 'vue'
import { showToast } from 'vant'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import { withMobileConfirm } from '@/utils/confirm'
import { hoursLeft, monthDay, monthDayTime } from '@/utils/format'

// UC-P-02：家长凭孩子的手机号或学号发起绑定，孩子在自己的账号里 24 小时内确认
const RELATIONS = ['父亲', '母亲', '祖辈', '其他监护人']

const account = ref('')
const relation = ref('')
const sending = ref(false)
const error = ref('')
const result = ref(null) // {binding, duplicate, message}
const rows = ref(null)
const loadError = ref('')

const bound = computed(() => (rows.value || []).filter((b) => b.status === 'BOUND'))
const pending = computed(() => (rows.value || []).filter((b) => b.status === 'PENDING'))
const history = computed(() => (rows.value || []).filter((b) => ['REJECTED', 'EXPIRED', 'UNBOUND'].includes(b.status)))

const STATUS_NOTE = {
  REJECTED: '对方已拒绝本次绑定',
  EXPIRED: '超过 24 小时未确认，已失效',
}

async function load() {
  try {
    rows.value = await http.get('/parent/bindings')
    loadError.value = ''
  } catch (e) {
    loadError.value = e.message
  }
}

function onInput(e) {
  account.value = e.target.value.replace(/\s/g, '').slice(0, 32)
  e.target.value = account.value
  error.value = ''
}

async function apply() {
  result.value = null
  if (!account.value) {
    error.value = '请输入孩子的手机号或学号'
    return
  }
  if (/^\d+$/.test(account.value) && account.value.startsWith('1') && account.value.length !== 11) {
    error.value = '手机号是 11 位数字'
    return
  }
  sending.value = true
  try {
    result.value = await http.post('/parent/bindings', { account: account.value, relation: relation.value || undefined })
    account.value = ''
    load()
  } catch (e) {
    error.value = e.message
  } finally {
    sending.value = false
  }
}

// 改称呼：底部弹出选择，选"不填"清空。Vant 先关面板再触发 select，所以目标孩子单独存，不随面板关闭清空
const relationFor = ref(null)
const relationOpen = ref(false)
const relationActions = computed(() => [...RELATIONS.map((r) => ({ name: r })), { name: '不填', color: 'var(--ink-3)' }])

function openRelation(b) {
  relationFor.value = b
  relationOpen.value = true
}

async function setRelation(action) {
  const b = relationFor.value
  if (!b) return
  try {
    await http.put(`/parent/bindings/${b.id}/relation`, { relation: action.name === '不填' ? '' : action.name })
    showToast('已修改')
    load()
  } catch (e) {
    showToast(e.message)
  }
}

async function unbind(b) {
  try {
    const r = await withMobileConfirm(
      (confirm) => http.del(`/parent/bindings/${b.id}`, confirm ? { confirm: true } : undefined),
      ['CONFIRM_REQUIRED'],
      { title: `解绑${b.realName || b.nickname}`, confirmText: '解绑' },
    )
    if (r === undefined) return
    showToast('已解绑')
    load()
  } catch (e) {
    showToast(e.message)
    load()
  }
}

onMounted(load)
</script>

<template>
  <MobilePage title="绑定孩子" back="/parent">
    <section class="block">
      <form class="sheet" novalidate @submit.prevent="apply">
        <label class="form-row">
          <span class="label">孩子的手机号或学号</span>
          <input
            :value="account"
            class="input"
            type="text"
            inputmode="text"
            autocomplete="off"
            spellcheck="false"
            maxlength="32"
            placeholder="如 13800000001 或 S2026001"
            @input="onInput"
          />
        </label>
        <div class="form-row">
          <span class="label">我是孩子的（选填）</span>
          <div class="chips" role="radiogroup" aria-label="关系">
            <button
              v-for="r in RELATIONS"
              :key="r"
              type="button"
              class="chip"
              role="radio"
              :aria-checked="relation === r"
              :class="{ on: relation === r }"
              @click="relation = relation === r ? '' : r"
            >{{ r }}</button>
          </div>
        </div>
        <p v-if="error" class="error small" role="alert">{{ error }}</p>
        <button class="btn btn--block" type="submit" :disabled="sending">{{ sending ? '提交中…' : '发起绑定' }}</button>
        <p class="muted small hint">孩子会在自己的账号里收到申请，24 小时内确认后才能看到孩子的学情。每个孩子最多 3 位家长，每位家长最多绑定 5 个孩子。</p>
      </form>

      <div v-if="result" class="result sheet" role="status">
        <p>
          <b>{{ result.binding.realName || result.binding.nickname }}</b>
          <span class="muted small">{{ result.binding.maskedPhone }}</span>
          <span class="tag" :class="{ 'tag--accent': result.binding.status === 'BOUND' }">
            {{ result.binding.status === 'BOUND' ? '已绑定' : '等孩子确认' }}
          </span>
        </p>
        <p class="muted small">{{ result.message }}</p>
      </div>
    </section>

    <p v-if="!rows && !loadError" class="muted">加载中…</p>
    <p v-else-if="loadError" class="empty-note">
      {{ loadError }}
      <button class="btn btn--ghost btn--sm" type="button" @click="load">重试</button>
    </p>
    <template v-else-if="rows">
      <section class="block">
        <h2 class="section-title">已绑定</h2>
        <p v-if="!bound.length" class="empty-note">还没有绑定孩子。在上面输入孩子的手机号或学号发起申请。</p>
        <ul v-else class="list-sheet">
          <li v-for="b in bound" :key="b.id" class="row">
            <router-link :to="`/parent/children/${b.studentId}`" class="stack main">
              <span class="name">{{ b.realName || b.nickname }}</span>
              <span class="muted small">
                {{ [b.grade, b.relation ? '我是' + b.relation : null, monthDay(b.boundAt) + '绑定'].filter(Boolean).join(' · ') }}
              </span>
            </router-link>
            <button type="button" class="link-btn small" @click="openRelation(b)">改称呼</button>
            <button type="button" class="link-btn danger small" @click="unbind(b)">解绑</button>
          </li>
        </ul>
      </section>

      <section v-if="pending.length" class="block">
        <h2 class="section-title">等孩子确认</h2>
        <ul class="list-sheet">
          <li v-for="b in pending" :key="b.id" class="row">
            <span class="stack main">
              <span class="name">{{ b.nickname }} <span class="muted small">{{ b.maskedPhone }}</span></span>
              <span class="muted small">{{ monthDayTime(b.applyAt) }} 发起 · 还剩 {{ hoursLeft(b.expireAt) }} 小时</span>
            </span>
            <span class="tag">审核中</span>
          </li>
        </ul>
      </section>

      <section v-if="history.length" class="block">
        <h2 class="section-title">未成功与已解绑</h2>
        <ul class="list-sheet">
          <li v-for="b in history" :key="b.id" class="row">
            <span class="stack main">
              <span class="name">{{ b.nickname }} <span class="muted small">{{ b.maskedPhone }}</span></span>
              <span class="small" :class="b.status === 'REJECTED' ? 'reason' : 'muted'">
                <template v-if="b.status === 'UNBOUND'">{{ monthDay(b.unbindAt) }}解绑，已不能查看孩子的学情</template>
                <template v-else>{{ STATUS_NOTE[b.status] }}<template v-if="b.rejectReason">：{{ b.rejectReason }}</template></template>
              </span>
            </span>
            <span class="tag" :class="{ 'tag--red': b.status === 'REJECTED' }">
              {{ { REJECTED: '已拒绝', EXPIRED: '已失效', UNBOUND: '已解绑' }[b.status] }}
            </span>
          </li>
        </ul>
        <p class="muted small hint">可以和孩子确认手机号或学号后，在上面重新发起。</p>
      </section>
    </template>
    <van-action-sheet v-model:show="relationOpen" :title="relationFor ? `我是${relationFor.realName || relationFor.nickname}的` : ''"
      :actions="relationActions" cancel-text="取消" close-on-click-action @select="setRelation" />
  </MobilePage>
</template>

<style scoped>
.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.chip {
  height: 32px;
  padding: 0 12px;
  border: 1px solid var(--rule-strong);
  border-radius: var(--radius);
  background: var(--sheet);
  color: var(--ink-2);
  font: inherit;
  font-size: 14px;
  cursor: pointer;
}

.chip.on {
  border-color: var(--accent);
  background: var(--accent-wash);
  color: var(--accent);
}

.error {
  margin: -6px 0 12px;
  color: var(--red);
}

.hint {
  margin: 10px 0 0;
}

.result {
  margin-top: 12px;
}

.result p {
  display: flex;
  flex-wrap: wrap;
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

.main {
  flex: 1;
  color: var(--ink);
}

a.main:hover {
  text-decoration: none;
}

a.main:hover .name {
  color: var(--accent);
}

.name {
  font-size: 16px;
}

.danger {
  flex-shrink: 0;
  color: var(--red);
}

.reason {
  color: var(--red);
}
</style>
