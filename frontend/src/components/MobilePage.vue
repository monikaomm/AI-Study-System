<script setup>
import { useRouter } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'

// 学生 / 家长端二级页面的外壳：返回 + 标题（衬线）+ 右侧操作
const props = defineProps({
  title: { type: String, required: true },
  back: { type: [String, Boolean], default: true }, // true = 浏览器后退；字符串 = 指定路径
})
const router = useRouter()

function goBack() {
  if (typeof props.back === 'string') router.push(props.back)
  else if (window.history.length > 1) router.back()
  else router.push('/')
}
</script>

<template>
  <div class="mpage">
    <header class="mhead">
      <button v-if="back" class="back" type="button" aria-label="返回" @click="goBack">
        <AppIcon name="back" :size="22" />
      </button>
      <h1 class="serif">{{ title }}</h1>
      <div class="right"><slot name="right" /></div>
    </header>
    <div class="page"><slot /></div>
  </div>
</template>

<style scoped>
.mhead {
  position: sticky;
  top: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  gap: 4px;
  height: 52px;
  padding: 0 8px;
  margin-bottom: 12px;
  border-bottom: 1px solid var(--rule);
  background: var(--paper);
}

.mhead h1 {
  flex: 1;
  margin-left: 4px;
  font-size: 19px;
}

.back {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border: 0;
  border-radius: var(--radius);
  background: none;
  color: var(--ink);
  cursor: pointer;
}

.back:hover {
  background: var(--paper-sunk);
}

.right {
  padding-right: 8px;
  font-size: 14px;
}
</style>
