<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showToast } from 'vant'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import AppIcon from '@/components/AppIcon.vue'
import { monthDayTime } from '@/utils/format'

// UC-P-08 / UC-P-03：老师的反馈与家长的回复；也可以主动联系孩子的任课老师
const router = useRouter()
const conversations = ref(null)
const teachers = ref([])
const error = ref('')
const writing = ref(null) // 正在写给的老师
const text = ref('')
const sending = ref(false)

// 同一位老师教多个孩子时合并成一行
const teacherRows = computed(() => {
  const map = new Map()
  for (const t of teachers.value) {
    const row = map.get(t.teacherId) || { teacherId: t.teacherId, nickname: t.nickname, about: [] }
    row.about.push(`${t.studentName || '孩子'} · ${t.className}`)
    map.set(t.teacherId, row)
  }
  return [...map.values()]
})

async function load() {
  error.value = ''
  try {
    ;[conversations.value, teachers.value] = await Promise.all([http.get('/conversations'), http.get('/parent/teachers')])
  } catch (e) {
    error.value = e.message
  }
}

async function send() {
  const content = text.value.trim()
  if (!content) return showToast('消息不能为空')
  sending.value = true
  try {
    const r = await http.post('/parent/messages', { teacherId: writing.value.teacherId, content })
    router.push(`/parent/messages/${r.conversationId}`)
  } catch (e) {
    showToast(e.message)
  } finally {
    sending.value = false
  }
}

onMounted(load)
</script>

<template>
  <MobilePage title="老师消息" back="/parent">
    <p v-if="!conversations && !error" class="muted">加载中…</p>
    <p v-else-if="error" class="empty-note">
      {{ error }}
      <button class="btn btn--ghost btn--sm" type="button" @click="load">重试</button>
    </p>
    <template v-else-if="conversations">
      <p v-if="!conversations.length" class="empty-note">还没有和老师的消息。老师发来的学习反馈会出现在这里，你也可以在下面联系孩子的老师。</p>
      <ul v-else class="list-sheet block">
        <li v-for="c in conversations" :key="c.id">
          <router-link :to="`/parent/messages/${c.id}`" class="row">
            <span class="stack">
              <span class="title" :class="{ unread: c.unread }">{{ c.title }}<span v-if="c.type === 'GROUP'" class="tag tag-sm">群</span></span>
              <span class="muted small preview">{{ c.lastMessage || '（暂无消息）' }}</span>
            </span>
            <span class="side">
              <span class="muted small">{{ c.lastMsgAt ? monthDayTime(c.lastMsgAt) : '' }}</span>
              <span v-if="c.unread" class="count num">{{ c.unread }}</span>
            </span>
          </router-link>
        </li>
      </ul>

      <h2 class="section-title">联系老师</h2>
      <p v-if="!teacherRows.length" class="empty-note">孩子还没有加入班级，或还没有绑定孩子。</p>
      <ul v-else class="list-sheet">
        <li v-for="t in teacherRows" :key="t.teacherId">
          <button type="button" class="row" @click="writing = writing?.teacherId === t.teacherId ? null : t; text = ''">
            <span class="stack">
              <span>{{ t.nickname || '老师' }} 老师</span>
              <span class="muted small">{{ t.about.join('；') }}</span>
            </span>
            <AppIcon name="pencil" :size="18" class="muted" />
          </button>
          <form v-if="writing?.teacherId === t.teacherId" class="write" novalidate @submit.prevent="send">
            <textarea v-model="text" class="textarea" maxlength="500" rows="3" placeholder="想和老师说的话（不超过 500 字）" />
            <div class="spread">
              <span class="muted small">{{ text.length }} / 500</span>
              <button class="btn btn--sm" type="submit" :disabled="sending">发送</button>
            </div>
          </form>
        </li>
      </ul>
    </template>
  </MobilePage>
</template>

<style scoped>
.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  padding: 12px 0;
  border: 0;
  background: none;
  color: var(--ink);
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.row:hover {
  text-decoration: none;
}

.title.unread {
  font-weight: 600;
}

.tag-sm {
  margin-left: 6px;
  line-height: 18px;
}

.preview {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 1;
}

.side {
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  align-items: flex-end;
  gap: 4px;
}

.count {
  min-width: 18px;
  padding: 0 5px;
  border-radius: 2px;
  background: var(--accent);
  color: #fff;
  font-size: 12px;
  line-height: 18px;
  text-align: center;
}

.write {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding-bottom: 12px;
}
</style>
