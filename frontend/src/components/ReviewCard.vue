<script setup>
import { onMounted, ref } from 'vue'
import { http } from '@/api/http'
import AskAi from '@/components/AskAi.vue'
import AuthImage from '@/components/AuthImage.vue'

const props = defineProps({ task: { type: Object, required: true }, canCheckin: Boolean })
defineEmits(['checkin'])
const card = ref(null)
const loading = ref(true)
const error = ref('')
async function load() {
  loading.value = true
  error.value = ''
  try { card.value = await http.get(`/student/plan-tasks/${props.task.id}/review`) }
  catch (e) { error.value = e.message }
  finally { loading.value = false }
}
onMounted(load)
</script>

<template>
  <section class="review-card">
    <h2 class="serif">{{ task.kpName }} · 复习卡片</h2>
    <p v-if="loading" class="muted">正在整理你的错题…</p>
    <div v-else-if="error" role="alert"><p>{{ error }}</p><button class="btn" @click="load">重试</button></div>
    <template v-else-if="card">
      <p class="muted small">{{ task.subjectName }} · {{ card.chapter }}</p>
      <section class="sheet">
        <h3>先回忆，再核对</h3>
        <ol>
          <li>不看答案，写出“{{ card.kpName }}”的核心概念、公式及适用条件。</li>
          <li>重看下面的错题，在纸上重新推导，找出上次出错的一步。</li>
          <li>展开答案核对，用一句话总结下次如何避免同样的错误。没有参考答案时，可向老师核对。</li>
        </ol>
      </section>
      <h3>你的相关错题</h3>
      <p v-if="!card.examples.length" class="muted">暂无可展示的相关错题。请对照课本中“{{ card.kpName }}”的定义和例题复习，也可以在下方请求讲解。</p>
      <article v-for="w in card.examples" :key="w.id" class="sheet example">
        <p class="stem">{{ w.stem }}</p>
        <AuthImage v-if="w.imageUrl" :src="w.imageUrl" alt="错题原图" class="original" />
        <p v-for="(option, i) in w.options || []" :key="i">{{ option }}</p>
        <p class="small">上次作答：{{ w.myAnswer || '未记录' }} · 错因：{{ w.wrongReason || '尚未标注' }}</p>
        <details>
          <summary>查看参考答案与解析</summary>
          <p class="stem">参考答案：{{ w.correctAnswer || '尚未录入，请向老师核对' }}</p>
          <p v-if="w.analysis" class="stem">解析：{{ w.analysis }}</p>
          <p v-else class="muted small">暂无解析，可在错题详情中针对这道题提问。</p>
        </details>
        <router-link :to="`/student/wrong-book/${w.id}`" class="small">查看完整错题 / 针对本题答疑</router-link>
      </article>
      <h3>需要知识点讲解？</h3>
      <p class="muted small">可编辑下面的问题后发送。AI 讲解仅供参考；演示模式下返回示例回答。</p>
      <AskAi :target="{ kpId: card.kpId }" :initial-text="`请讲解${card.kpName}的核心概念、适用条件和常见误区，并给一道带分步解析的例题。`" />
      <button v-if="canCheckin" class="btn btn--block finish" @click="$emit('checkin')">复习完成，记录用时与心得</button>
      <p v-else class="muted small">这项任务当前不可打卡，仍可阅读复习内容。</p>
    </template>
  </section>
</template>

<style scoped>
.review-card { padding: 28px 20px; max-width: 720px; margin: auto; }
h2 { padding-right: 24px; font-size: 22px; }
h3 { margin: 18px 0 10px; font-size: 16px; }
ol { padding-left: 22px; line-height: 1.8; }
.example { margin-bottom: 12px; }
.stem { white-space: pre-wrap; overflow-wrap: anywhere; }
.original { max-width: 100%; max-height: 300px; object-fit: contain; }
summary { cursor: pointer; color: var(--accent); margin: 12px 0; }
.finish { margin-top: 20px; }
</style>
