<script setup>
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { http } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import { monthDayTime, mastery } from '@/utils/format'

// 一段对话（教师端桌面、家长 / 学生端手机共用）：不做聊天气泡，按作业本的样子一条条往下记，自己发的左边一道墨绿竖线。
// 私聊里家长 / 学生可以对老师的消息"确认收到"（UC-P-10），老师那边对应消息显示"已确认"。
const props = defineProps({ conversationId: { type: [Number, String], required: true } })
const emit = defineEmits(['loaded', 'sent', 'error'])

const conv = ref(null)
const messages = ref([])
const hasMore = ref(false)
const loading = ref(false)
const text = ref('')
const sending = ref(false)
const sendError = ref('')
const listEl = ref(null)
const auth = useAuthStore()
const acking = ref(false)

// 家长 / 学生在私聊里还有老师发来、没确认的消息时，显示"确认收到"
const needsConfirm = computed(() => auth.role !== 'TEACHER' && conv.value?.type === 'PRIVATE' && conv.value?.canSend
  && messages.value.some((m) => !m.mine && m.contentType !== 'ACK' && !m.confirmed))

async function confirm() {
  acking.value = true
  try {
    await http.post(`/conversations/${props.conversationId}/ack`)
    await load()
    emit('sent')
  } catch (e) {
    sendError.value = e.message
  } finally {
    acking.value = false
  }
}

async function load(older = false) {
  loading.value = true
  try {
    const before = older && messages.value.length ? messages.value[0].id : undefined
    const page = await http.get(`/conversations/${props.conversationId}/messages`, { before })
    conv.value = page.conversation
    messages.value = older ? [...page.messages, ...messages.value] : page.messages
    hasMore.value = page.hasMore
    emit('loaded', page.conversation)
    if (!older) {
      await nextTick()
      if (listEl.value) listEl.value.scrollTop = listEl.value.scrollHeight
    }
  } catch (e) {
    emit('error', e)
  } finally {
    loading.value = false
  }
}

async function send() {
  sendError.value = ''
  const content = text.value.trim()
  if (!content) return (sendError.value = '消息不能为空')
  if (content.length > 500) return (sendError.value = '消息不能超过 500 字')
  sending.value = true
  try {
    const m = await http.post(`/conversations/${props.conversationId}/messages`, { content })
    messages.value = [...messages.value, m]
    text.value = ''
    emit('sent', m)
    await nextTick()
    if (listEl.value) listEl.value.scrollTop = listEl.value.scrollHeight
  } catch (e) {
    sendError.value = e.message
  } finally {
    sending.value = false
  }
}

watch(() => props.conversationId, () => {
  messages.value = []
  load()
})
onMounted(load)
defineExpose({ reload: () => load() })
</script>

<template>
  <div class="thread">
    <div ref="listEl" class="list">
      <button v-if="hasMore" type="button" class="link-btn more small" :disabled="loading" @click="load(true)">更早的消息</button>
      <p v-if="!loading && !messages.length" class="muted small empty">还没有消息。</p>
      <template v-for="m in messages" :key="m.id">
      <p v-if="m.contentType === 'ACK'" class="ack small muted">
        {{ m.mine ? '我' : m.senderName || '对方' }} 已确认收到 · {{ monthDayTime(m.sendTime) }}
      </p>
      <article v-else class="msg" :class="{ mine: m.mine }">
        <header class="meta small">
          <span class="who">{{ m.mine ? '我' : m.senderName || '对方' }}</span>
          <span class="muted">{{ monthDayTime(m.sendTime) }}</span>
          <span v-if="m.mine && conv?.type === 'PRIVATE'" class="muted">· {{ m.read ? '已读' : '未读' }}</span>
          <span v-if="m.mine && m.confirmed" class="confirmed">· 已确认</span>
        </header>
        <p class="content">{{ m.content }}</p>
        <section v-if="m.contentType === 'CARD'" class="card">
          <template v-if="m.card">
            <p class="card-head small"><b>{{ m.card.studentName || '学生' }}</b> 的学情 · 近 7 天新错题 <span class="num">{{ m.card.wrongLast7Days }}</span> 道</p>
            <ul v-if="m.card.weakPoints.length">
              <li v-for="(k, i) in m.card.weakPoints" :key="i" class="spread small">
                <span>{{ k.kpName }}</span>
                <span class="muted">累计错 {{ k.errorCount }} 次 · 掌握度 <span class="num" :class="{ low: k.mastery < 0.4 }">{{ mastery(k.mastery) }}</span></span>
              </li>
            </ul>
            <p v-else class="muted small">目前没有达到弱项标准的知识点。</p>
          </template>
          <p v-else class="muted small">学情卡片已不可查看（绑定已解除或学生已离开班级）。</p>
        </section>
      </article>
      </template>
    </div>

    <div v-if="needsConfirm" class="confirm-bar">
      <span class="small muted">看完了可以告诉老师一声</span>
      <button type="button" class="btn btn--ghost btn--sm" :disabled="acking" @click="confirm">{{ acking ? '确认中…' : '确认收到' }}</button>
    </div>

    <form v-if="conv?.canSend !== false" class="composer" novalidate @submit.prevent="send">
      <textarea v-model="text" class="textarea" maxlength="500" rows="3" placeholder="写点什么…（不超过 500 字）" />
      <div class="spread">
        <span class="small" :class="sendError ? 'err' : 'muted'">{{ sendError || `${text.length} / 500` }}</span>
        <button class="btn btn--sm" type="submit" :disabled="sending">{{ sending ? '发送中…' : '发送' }}</button>
      </div>
    </form>
    <p v-else class="muted small readonly">{{ conv?.type === 'GROUP' ? '这个群只有建群的老师能发言。' : '对方账号已注销，或已不在同一个班 / 不再绑定，不能再发送。' }}</p>
  </div>
</template>

<style scoped>
.thread {
  display: flex;
  flex-direction: column;
  min-height: 0;
  height: 100%;
}

.list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

.more {
  display: block;
  margin: 0 auto 8px;
}

.empty {
  padding: 18px 0;
  text-align: center;
}

.msg {
  padding: 10px 0 10px 12px;
  border-bottom: 1px solid var(--rule);
  border-left: 2px solid transparent;
}

.msg.mine {
  border-left-color: var(--accent);
}

.meta {
  display: flex;
  gap: 8px;
}

.who {
  color: var(--ink-2);
  font-weight: 600;
}

.content {
  margin: 4px 0 0;
  white-space: pre-wrap;
  word-break: break-word;
}

/* 学情卡片：夹在消息里的一张小纸条 */
.card {
  margin-top: 8px;
  padding: 10px 12px;
  border: 1px dashed var(--rule-strong);
  border-radius: var(--radius);
  background: var(--paper);
}

.card-head {
  margin: 0 0 6px;
}

.card ul {
  margin: 0;
  padding: 0;
  list-style: none;
}

.card li {
  padding: 3px 0;
}

.low {
  color: var(--red);
}

.composer {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding-top: 10px;
}

.err {
  color: var(--red);
}

.readonly {
  margin: 10px 0 0;
}

/* 确认收到：一行小字，不占一条消息的位置 */
.ack {
  margin: 0;
  padding: 6px 0 6px 12px;
  border-bottom: 1px solid var(--rule);
}

.confirmed {
  color: var(--accent);
}

.confirm-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding-top: 10px;
}
</style>
