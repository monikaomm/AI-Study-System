<script setup>
import { ref } from 'vue'
import { useRoute } from 'vue-router'
import { useNotificationStore } from '@/stores/notifications'
import MobilePage from '@/components/MobilePage.vue'
import ChatThread from '@/components/ChatThread.vue'

const route = useRoute()
const notes = useNotificationStore()
const title = ref('老师消息')
const error = ref('')

function onLoaded(c) {
  title.value = c.title
  notes.refresh()
  notes.refreshMessages()
}
</script>

<template>
  <MobilePage :title="title" back="/student/messages">
    <p v-if="error" class="empty-note">{{ error }}</p>
    <div v-else class="wrap">
      <ChatThread :conversation-id="route.params.id" @loaded="onLoaded" @error="(e) => (error = e.message)" />
    </div>
  </MobilePage>
</template>

<style scoped>
/* 页头 52px + 上下留白：消息区滚动，输入框始终在底部 */
.wrap {
  height: calc(100vh - 52px - 12px - 32px);
}
</style>
