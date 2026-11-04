<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { http } from '@/api/http'

// UC-C-08 后台概览：各表规模 + 待处理量，以及 UC-A-04 的 AI 配置（只读）
const data = ref(null)
const ai = ref(null)
const health = ref(null)
const loading = ref(true)

async function load() {
  loading.value = true
  try {
    const [o, a] = await Promise.all([http.get('/admin/overview'), http.get('/admin/ai-config')])
    data.value = o
    ai.value = a
    health.value = await http.get('/admin/ai-health')
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

onMounted(load)

const cards = [
  { key: 'users', label: '账号总数' },
  { key: 'students', label: '学生' },
  { key: 'teachers', label: '教师' },
  { key: 'parents', label: '家长' },
  { key: 'admins', label: '管理员' },
  { key: 'questions', label: '题库题目' },
  { key: 'classes', label: '班级' },
  { key: 'papers', label: '试卷与作业' },
]
</script>

<template>
  <div class="page">
    <header class="page-head">
      <h1 class="serif">概览</h1>
      <button class="link-btn small" type="button" @click="load">刷新</button>
    </header>

    <p v-if="loading" class="empty-note">加载中…</p>

    <template v-else-if="data">
      <section class="sheet">
        <h2 class="section-title">数据规模</h2>
        <ul class="stats">
          <li v-for="c in cards" :key="c.key">
            <span class="num big">{{ data[c.key] }}</span>
            <span class="muted small">{{ c.label }}</span>
          </li>
        </ul>
      </section>

      <section class="sheet">
        <h2 class="section-title">待处理</h2>
        <div class="todos">
          <router-link to="/admin/audit" class="todo" :class="{ zero: !data.pendingAudits }">
            <span class="num">{{ data.pendingAudits }}</span>
            <span>道题等待审核</span>
          </router-link>
          <router-link to="/admin/content" class="todo" :class="{ zero: !data.blockedContent }">
            <span class="num">{{ data.blockedContent }}</span>
            <span>条内容被拦截待处理</span>
          </router-link>
        </div>
      </section>

      <section class="sheet">
        <h2 class="section-title">AI 配置</h2>
        <p class="hint small muted">{{ ai.note }}</p>
        <p v-if="health && health.successes != null" class="small">今日调用 {{ health.todayCalls }} / {{ health.dailyLimit }} · 成功 {{ health.successes }} · 失败 {{ health.failures }} · 处理中 {{ health.inFlight }}</p>
        <dl class="kv">
          <dt>当前实现</dt>
          <dd>
            <code>{{ ai.provider }}</code>
            <span v-if="ai.mock" class="tag">Mock</span>
          </dd>
          <dt>超时</dt>
          <dd class="num">{{ ai.timeoutMillis }} ms</dd>
          <dt>限流</dt>
          <dd class="num">每分钟 {{ ai.questionsPerMinute }} 次</dd>
        </dl>
        <p class="hint small muted">
          这些值来自 <code>app.ai.*</code>（application.yml 或环境变量），后台只读展示 ——
          换真实大模型只需替换 <code>AiTutorService</code> 的实现类，前端与后台都不用改。
        </p>
      </section>
    </template>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 18px;
}

.page-head h1 {
  margin: 0;
  font-size: 26px;
}

.stats {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(120px, 1fr));
  gap: 14px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.stats li {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 14px 12px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--paper);
}

.big {
  font-size: 24px;
  font-weight: 600;
}

.todos {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
}

.todo {
  display: flex;
  align-items: baseline;
  gap: 8px;
  padding: 14px 18px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  color: var(--ink);
}

.todo:hover {
  text-decoration: none;
  border-color: var(--accent);
}

.todo .num {
  font-size: 22px;
  font-weight: 600;
  color: var(--accent);
}

.todo.zero .num {
  color: var(--ink-3);
}

.hint {
  margin: 0 0 12px;
  line-height: 1.7;
}

.hint code,
.kv code {
  padding: 1px 5px;
  border-radius: 2px;
  background: var(--paper);
  font-family: var(--font-mono);
  font-size: 12px;
}

.kv {
  display: grid;
  grid-template-columns: 80px 1fr;
  gap: 8px 14px;
  margin: 0 0 14px;
}

.kv dt {
  color: var(--ink-3);
}

.kv dd {
  margin: 0;
}
</style>
