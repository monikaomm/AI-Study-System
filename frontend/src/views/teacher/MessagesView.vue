<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { http } from '@/api/http'
import { useNotificationStore } from '@/stores/notifications'
import ChatThread from '@/components/ChatThread.vue'
import { monthDayTime } from '@/utils/format'

// UC-T-12 家校沟通：左侧会话，右侧对话；"给家长发反馈"选学生和家长（可附学情卡片），"班级通知"发给全班学生和家长
const route = useRoute()
const router = useRouter()
const notes = useNotificationStore()
const conversations = ref([])
const activeId = ref(null)
const thread = ref(null)
const classes = ref([])

const active = computed(() => conversations.value.find((c) => c.id === activeId.value))

async function loadConversations() {
  conversations.value = await http.get('/conversations')
  const wanted = Number(route.query.c)
  if (wanted && conversations.value.some((c) => c.id === wanted)) activeId.value = wanted
  else if (!activeId.value && conversations.value.length) activeId.value = conversations.value[0].id
}

function open(c) {
  activeId.value = c.id
  router.replace({ query: { c: c.id } })
}

function onLoaded() {
  // 打开即已读：刷新列表里的未读数与侧栏角标
  const c = active.value
  if (c) c.unread = 0
  notes.refresh()
  notes.refreshMessages()
}

// ---------------------------------------------------------------- 发反馈
const feedbackOpen = ref(false)
const fb = reactive({ clazzId: null, studentId: null, parentId: null, content: '', withCard: true })
const roster = ref([])
const fbError = ref('')
const student = computed(() => roster.value.find((s) => s.studentId === fb.studentId))

watch(() => fb.clazzId, async (id) => {
  fb.studentId = null
  fb.parentId = null
  roster.value = id ? await http.get(`/teacher/classes/${id}/parents`) : []
})
watch(() => fb.studentId, () => {
  fb.parentId = student.value?.parents.length === 1 ? student.value.parents[0].parentId : null
})

function openFeedback() {
  fbError.value = ''
  if (!fb.clazzId && classes.value.length) fb.clazzId = classes.value[0].id
  feedbackOpen.value = true
}

async function sendFeedback() {
  fbError.value = ''
  if (!fb.studentId) return (fbError.value = '请选择学生')
  if (!student.value.parents.length) return (fbError.value = '该生暂无绑定家长')
  if (!fb.parentId) return (fbError.value = '请选择家长')
  if (!fb.content.trim()) return (fbError.value = '消息不能为空')
  try {
    const r = await http.post('/teacher/feedback', { studentId: fb.studentId, parentId: fb.parentId, content: fb.content, withCard: fb.withCard })
    feedbackOpen.value = false
    fb.content = ''
    const wasOpen = activeId.value === r.conversationId
    await loadConversations()
    open(conversations.value.find((c) => c.id === r.conversationId) || { id: r.conversationId })
    if (wasOpen) thread.value?.reload() // 同一个会话：手动刷新，否则看不到刚发的
    ElMessage.success('已发送')
  } catch (e) {
    fbError.value = e.message
  }
}

// ---------------------------------------------------------------- 班级通知
const noticeOpen = ref(false)
const notice = reactive({ clazzId: null, title: '', content: '' })
const noticeError = ref('')

function openNotice() {
  noticeError.value = ''
  if (!notice.clazzId && classes.value.length) notice.clazzId = classes.value[0].id
  noticeOpen.value = true
}

async function sendNotice() {
  noticeError.value = ''
  if (!notice.title.trim() || !notice.content.trim()) return (noticeError.value = '标题和内容都要填')
  try {
    const r = await http.post(`/teacher/classes/${notice.clazzId}/notices`, { title: notice.title, content: notice.content })
    noticeOpen.value = false
    Object.assign(notice, { title: '', content: '' })
    ElMessage.success(`已通知 ${r.studentCount} 名学生、${r.parentCount} 位家长`)
  } catch (e) {
    noticeError.value = e.message
  }
}

onMounted(async () => {
  classes.value = await http.get('/teacher/classes')
  await loadConversations()
})
</script>

<template>
  <div class="messages">
    <header class="page-head">
      <h1 class="serif">家校</h1>
      <div class="tools">
        <el-button :disabled="!classes.length" @click="openNotice">班级通知</el-button>
        <el-button type="primary" :disabled="!classes.length" @click="openFeedback">给家长发反馈</el-button>
      </div>
    </header>

    <div v-if="!conversations.length" class="empty-note">
      还没有和家长的消息。点右上角“给家长发反馈”，选学生和家长，可以附上这个学生的学情卡片。
    </div>
    <div v-else class="two-pane">
      <ul class="conv-list">
        <li v-for="c in conversations" :key="c.id">
          <button type="button" :class="{ on: c.id === activeId }" @click="open(c)">
            <span class="stack">
              <span class="name" :class="{ unread: c.unread }">{{ c.title }}<span v-if="c.type === 'GROUP'" class="tag tag-sm">群</span></span>
              <span class="muted small preview">{{ c.lastMessage || '（暂无消息）' }}</span>
            </span>
            <span class="side">
              <span class="muted small">{{ c.lastMsgAt ? monthDayTime(c.lastMsgAt) : '' }}</span>
              <span v-if="c.unread" class="count num">{{ c.unread }}</span>
            </span>
          </button>
        </li>
      </ul>
      <section v-if="activeId" class="panel">
        <h2 class="serif thread-title">{{ active?.title }}</h2>
        <div class="thread-wrap">
          <ChatThread ref="thread" :conversation-id="activeId" @loaded="onLoaded" @sent="loadConversations"
            @error="(e) => ElMessage.error(e.message)" />
        </div>
      </section>
    </div>

    <el-dialog v-model="feedbackOpen" title="给家长发反馈" width="min(520px, 94vw)">
      <el-form label-position="top" @submit.prevent="sendFeedback">
        <div class="grid2">
          <el-form-item label="班级">
            <el-select v-model="fb.clazzId">
              <el-option v-for="c in classes" :key="c.id" :label="c.name" :value="c.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="学生">
            <el-select v-model="fb.studentId" filterable placeholder="选择学生" no-data-text="班里还没有学生">
              <el-option v-for="s in roster" :key="s.studentId" :label="s.studentName || `学生 ${s.studentId}`" :value="s.studentId">
                {{ s.studentName || `学生 ${s.studentId}` }}<span v-if="!s.parents.length" class="muted small">（未绑定家长）</span>
              </el-option>
            </el-select>
          </el-form-item>
        </div>
        <el-form-item v-if="student" label="家长">
          <p v-if="!student.parents.length" class="muted small no-parent">该生暂无绑定家长，可以先请学生在“我的家长”里确认家长的绑定申请。</p>
          <el-radio-group v-else v-model="fb.parentId">
            <el-radio v-for="p in student.parents" :key="p.parentId" :value="p.parentId">
              {{ p.nickname || '家长' }}<template v-if="p.relation">（{{ p.relation }}）</template>
            </el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="内容">
          <el-input v-model="fb.content" type="textarea" :autosize="{ minRows: 4, maxRows: 8 }" maxlength="500" show-word-limit
            placeholder="如：这周在“根的判别式”上错得比较多，建议周末再练几道。" />
        </el-form-item>
        <el-checkbox v-model="fb.withCard" class="card-check">附上这个学生的学情卡片（近 7 天错题数、弱项 TOP 3，家长打开时按当时的数据显示）</el-checkbox>
      </el-form>
      <p v-if="fbError" class="err small" role="alert">{{ fbError }}</p>
      <template #footer>
        <el-button @click="feedbackOpen = false">取消</el-button>
        <el-button type="primary" @click="sendFeedback">发送</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="noticeOpen" title="班级通知" width="min(480px, 94vw)">
      <el-form label-position="top" @submit.prevent="sendNotice">
        <el-form-item label="班级">
          <el-select v-model="notice.clazzId">
            <el-option v-for="c in classes" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="标题"><el-input v-model="notice.title" maxlength="40" show-word-limit placeholder="如：期中考试安排" /></el-form-item>
        <el-form-item label="内容"><el-input v-model="notice.content" type="textarea" :autosize="{ minRows: 4, maxRows: 8 }" maxlength="500" show-word-limit /></el-form-item>
        <p class="muted small">本班学生和他们已绑定的家长都会在消息中心收到。同一个班 1 分钟内只能发一次。</p>
      </el-form>
      <p v-if="noticeError" class="err small" role="alert">{{ noticeError }}</p>
      <template #footer>
        <el-button @click="noticeOpen = false">取消</el-button>
        <el-button type="primary" @click="sendNotice">发送</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 18px;
}

.page-head h1 {
  font-size: 24px;
}

.two-pane {
  display: grid;
  grid-template-columns: 280px minmax(0, 1fr);
  gap: 18px;
  align-items: start;
}

.conv-list {
  margin: 0;
  padding: 0;
  list-style: none;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.conv-list li + li {
  border-top: 1px solid var(--rule);
}

.conv-list button {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  width: 100%;
  padding: 12px 14px;
  border: 0;
  border-left: 3px solid transparent;
  background: none;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.conv-list button:hover {
  background: var(--paper);
}

.conv-list button.on {
  border-left-color: var(--accent);
  background: var(--accent-wash);
}

.name {
  color: var(--ink);
}

.name.unread {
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

.panel {
  padding: 14px 18px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.thread-title {
  padding-bottom: 8px;
  border-bottom: 1px solid var(--rule);
  font-size: 18px;
}

.thread-wrap {
  height: calc(100vh - 220px);
  min-height: 360px;
}

.grid2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

/* 说明文字较长：允许换行，不撑宽对话框 */
.card-check {
  align-items: flex-start;
  height: auto;
  white-space: normal;
}

.card-check :deep(.el-checkbox__label) {
  white-space: normal;
  line-height: 1.5;
}

.no-parent {
  margin: 0;
}

.err {
  margin: 8px 0 0;
  color: var(--red);
}

@media (max-width: 900px) {
  .two-pane {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
