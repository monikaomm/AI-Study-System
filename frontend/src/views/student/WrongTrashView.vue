<script setup>
import { onMounted, ref } from 'vue'
import { showToast } from 'vant'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import { TYPE_LABEL, monthDay } from '@/utils/format'

const items = ref(null)
const error = ref('')
const restoring = ref(null)

async function load() {
  try {
    items.value = await http.get('/student/wrong-questions/trash')
  } catch (e) {
    error.value = e.message
  }
}

async function restore(t) {
  restoring.value = t.id
  try {
    await http.post(`/student/wrong-questions/${t.id}/restore`)
    items.value = items.value.filter((x) => x.id !== t.id)
    showToast('已恢复到错题本')
  } catch (e) {
    // 410 超过 30 天 / 409 已合并到其他错题：都不能再恢复，从列表里拿掉
    showToast(e.message)
    if (e.status === 410 || e.code === 'ALREADY_MERGED') items.value = items.value.filter((x) => x.id !== t.id)
  } finally {
    restoring.value = null
  }
}

onMounted(load)
</script>

<template>
  <MobilePage title="回收站" back="/student/wrong-book">
    <p class="muted small intro">删除的错题保留 30 天，期间可以恢复。合并掉的错题不能单独恢复。</p>
    <p v-if="error" class="empty-note">{{ error }}</p>
    <p v-else-if="items && !items.length" class="empty-note">回收站是空的。</p>
    <ul v-else-if="items" class="list-sheet">
      <li v-for="t in items" :key="t.id" class="row">
        <span class="stack">
          <span class="stem">{{ t.stem || '（未填写题干）' }}</span>
          <span class="muted small">
            {{ t.subjectName || '未分科' }} · {{ TYPE_LABEL[t.questionType] || '—' }} · {{ monthDay(t.deletedAt) }}删除
          </span>
          <span class="muted small">{{ monthDay(t.restoreDeadline) }}前可恢复</span>
        </span>
        <button class="btn btn--ghost btn--sm" type="button" :disabled="restoring === t.id" @click="restore(t)">恢复</button>
      </li>
    </ul>
  </MobilePage>
</template>

<style scoped>
.intro {
  margin: 0 0 12px;
}

.row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
}

.stack {
  flex: 1;
}

.stem {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.btn {
  flex-shrink: 0;
}
</style>
