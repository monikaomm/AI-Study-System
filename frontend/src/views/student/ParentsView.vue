<script setup>
import { computed, onMounted, ref } from 'vue'
import { showToast } from 'vant'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import { withMobileConfirm } from '@/utils/confirm'
import { hoursLeft, monthDay, monthDayTime } from '@/utils/format'

// UC-P-02 学生确认方：家长发起的绑定申请在这里确认 / 拒绝；已绑定的家长可以解绑
const rows = ref(null)
const loadError = ref('')
const busy = ref(null) // 正在处理的申请 id

const pending = computed(() => (rows.value || []).filter((b) => b.status === 'PENDING'))
const bound = computed(() => (rows.value || []).filter((b) => b.status === 'BOUND'))

async function load() {
  try {
    rows.value = await http.get('/student/bindings')
    loadError.value = ''
  } catch (e) {
    loadError.value = e.message
  }
}

function who(b) {
  return (b.parentNickname || '家长') + (b.relation ? `（${b.relation}）` : '')
}

async function handle(b, action) {
  busy.value = b.id
  try {
    await http.post(`/student/bindings/${b.id}/${action}`)
    showToast(action === 'confirm' ? '已确认绑定' : '已拒绝')
  } catch (e) {
    // 过期 / 已处理 / 人数已满：提示后刷新列表
    showToast(e.message)
  } finally {
    busy.value = null
    load()
  }
}

async function unbind(b) {
  try {
    const r = await withMobileConfirm(
      (confirm) => http.del(`/student/bindings/${b.id}`, confirm ? { confirm: true } : undefined),
      ['CONFIRM_REQUIRED'],
      { title: `解绑${b.parentNickname || '家长'}`, confirmText: '解绑' },
    )
    if (r === undefined) return
    showToast('已解绑')
  } catch (e) {
    showToast(e.message)
  }
  load()
}

onMounted(load)
</script>

<template>
  <MobilePage title="家长绑定">
    <p v-if="loadError" class="empty-note">{{ loadError }}</p>
    <template v-else-if="rows">
      <section v-if="pending.length" class="block">
        <h2 class="section-title">等你确认</h2>
        <div v-for="b in pending" :key="b.id" class="sheet request">
          <p class="spread top">
            <span class="stack">
              <b class="name">{{ who(b) }}</b>
              <span class="muted small">{{ b.maskedPhone }} · {{ monthDayTime(b.applyAt) }} 申请</span>
            </span>
            <span class="tag" :class="{ 'tag--red': hoursLeft(b.expireAt) <= 2 }">还剩 {{ hoursLeft(b.expireAt) }} 小时</span>
          </p>
          <p class="small what">确认后，对方可以查看你的错题、学情报告和学习计划，不能修改。不认识这个人就拒绝。</p>
          <div class="actions">
            <button class="btn btn--ghost" type="button" :disabled="busy === b.id" @click="handle(b, 'reject')">拒绝</button>
            <button class="btn" type="button" :disabled="busy === b.id" @click="handle(b, 'confirm')">确认绑定</button>
          </div>
        </div>
      </section>

      <section class="block">
        <h2 class="section-title">已绑定的家长</h2>
        <p v-if="!bound.length" class="empty-note">
          还没有家长绑定你的账号。家长在家长端输入你的手机号或学号发起申请后，会出现在这里等你确认。
        </p>
        <ul v-else class="list-sheet">
          <li v-for="b in bound" :key="b.id" class="row">
            <span class="stack main">
              <span class="name">{{ who(b) }}</span>
              <span class="muted small">{{ b.maskedPhone }} · {{ monthDay(b.boundAt) }}绑定</span>
            </span>
            <button type="button" class="link-btn danger small" @click="unbind(b)">解绑</button>
          </li>
        </ul>
        <p class="muted small hint">最多绑定 3 位家长。家长只能查看、不能修改你的学习数据；解绑后对方立即看不到。</p>
      </section>
    </template>
  </MobilePage>
</template>

<style scoped>
.request + .request {
  margin-top: 12px;
}

.top {
  align-items: flex-start;
  margin: 0 0 8px;
}

.name {
  font-size: 16px;
  font-weight: 600;
}

.what {
  margin: 0;
  color: var(--ink-2);
}

.row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
}

.main {
  flex: 1;
}

.row .name {
  font-weight: 400;
}

.danger {
  flex-shrink: 0;
  color: var(--red);
}

.hint {
  margin: 8px 0 0;
}
</style>
