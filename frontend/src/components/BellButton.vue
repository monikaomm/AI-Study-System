<script setup>
import { onMounted } from 'vue'
import { useNotificationStore } from '@/stores/notifications'
import AppIcon from '@/components/AppIcon.vue'

// 首页右上角的消息入口：铃铛 + 未读数（墨绿小方标，不用红色——未读不是"错"）
defineProps({ to: { type: String, required: true } })
const store = useNotificationStore()

onMounted(() => store.refresh())
</script>

<template>
  <router-link :to="to" class="bell" :aria-label="store.unread ? `消息，${store.unread} 条未读` : '消息'">
    <AppIcon name="bell" :size="20" />
    <span v-if="store.unread" class="badge num">{{ store.unread > 99 ? '99+' : store.unread }}</span>
  </router-link>
</template>

<style scoped>
.bell {
  position: relative;
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border-radius: var(--radius);
  color: var(--ink-3);
}

.bell:hover {
  background: var(--paper-sunk);
  color: var(--ink);
  text-decoration: none;
}

.badge {
  position: absolute;
  top: 2px;
  right: 0;
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  border-radius: 2px;
  background: var(--accent);
  color: #fff;
  font-size: 11px;
  line-height: 16px;
  text-align: center;
}
</style>
