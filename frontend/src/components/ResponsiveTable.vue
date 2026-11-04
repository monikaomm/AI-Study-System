<script setup>
import { useIsMobile } from '@/utils/responsive'

defineOptions({ inheritAttrs: false })

/**
 * 表格的响应式外壳。
 *
 * - 桌面（>720px）：原样渲染 el-table，属性与事件全部透传，页面按原来的写法放 el-table-column。
 * - 手机（≤720px）：不再出现横向滚动的表格，改成一行一张卡片，卡片内容由 #card 插槽决定。
 *
 * 用法：
 *   <ResponsiveTable :rows="rows" row-key="id" empty-text="没有数据">
 *     <el-table-column prop="title" label="标题" />
 *     <template #card="{ row }">
 *       <div class="card-title">{{ row.title }}</div>
 *       <div class="card-row"><span class="k">班级</span><span>{{ row.className }}</span></div>
 *     </template>
 *   </ResponsiveTable>
 */
defineProps({
  rows: { type: Array, default: () => [] },
  rowKey: { type: String, default: 'id' },
  emptyText: { type: String, default: '暂无数据' },
  loading: { type: Boolean, default: false },
})

const isMobile = useIsMobile()
</script>

<template>
  <el-table
    v-if="!isMobile"
    v-bind="$attrs"
    :data="rows"
    :empty-text="emptyText"
    :row-key="rowKey"
  >
    <slot />
  </el-table>

  <div v-else v-bind="$attrs">
    <p v-if="loading" class="empty-note">加载中…</p>
    <p v-else-if="!rows.length" class="empty-note">{{ emptyText }}</p>
    <ul v-else class="rt-cards">
      <li v-for="row in rows" :key="row[rowKey]">
        <slot name="card" :row="row" />
      </li>
    </ul>
  </div>
</template>

<style scoped>
.rt-cards {
  margin: 0;
  padding: 0;
  list-style: none;
}

.rt-cards > li {
  padding: 12px 14px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.rt-cards > li + li {
  margin-top: 10px;
}
</style>
