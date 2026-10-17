<script setup>
// 线描图标：1.6px 描边、跟随文字颜色，风格接近钢笔画的简笔，不用 emoji 也不引入图标字体
defineProps({
  name: { type: String, required: true },
  size: { type: [Number, String], default: 22 },
})

const PATHS = {
  home: ['M4 11.5 12 4.5l8 7', 'M6.5 9.8V19.5h11V9.8', 'M10 19.5v-5h4v5'],
  notebook: ['M6 3.5h12.5v17H6z', 'M9 3.5v17', 'M12 8.5h4', 'M12 12h4'],
  pencil: ['M4.5 19.5l1-4L15.8 5.2l3 3L8.5 18.5z', 'M13.8 7.2l3 3'],
  calendar: ['M4.5 5.5h15v14h-15z', 'M4.5 10h15', 'M8.5 3.5v4', 'M15.5 3.5v4'],
  camera: ['M4 8h3.2l1.8-2.5h6L16.8 8H20v11H4z', 'M12 16.2a3.2 3.2 0 1 0 0-6.4 3.2 3.2 0 0 0 0 6.4z'],
  chart: ['M3.5 19.5h17', 'M6.5 19.5V11', 'M11 19.5V6', 'M15.5 19.5v-5.5'],
  check: ['M5 12.5l4.3 4.3L19 7.2'],
  chevron: ['M9.5 6l6 6-6 6'],
  clipboard: ['M6 4.5h12v16H6z', 'M9.5 4.5V3h5v1.5', 'M9 10h6', 'M9 13.5h4'],
  logout: ['M10 5H5.5v14H10', 'M14 8l4 4-4 4', 'M18 12H9.5'],
}
</script>

<template>
  <svg
    :width="size"
    :height="size"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    stroke-width="1.6"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
  >
    <path v-for="(d, i) in PATHS[name]" :key="i" :d="d" />
  </svg>
</template>
