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
  back: ['M14.5 6l-6 6 6 6'],
  cross: ['M6.5 6.5l11 11', 'M17.5 6.5l-11 11'],
  plus: ['M12 5.5v13', 'M5.5 12h13'],
  users: ['M9 11a3.2 3.2 0 1 0 0-6.4A3.2 3.2 0 0 0 9 11z', 'M3.5 19.5c.6-3 2.8-5 5.5-5s4.9 2 5.5 5', 'M15.5 5a3 3 0 0 1 0 5.8', 'M17.5 14.6c1.6.6 2.7 2.4 3 4.9'],
  file: ['M6.5 3.5h8l3.5 3.5v13.5H6.5z', 'M14.5 3.5V7H18', 'M9 12h6', 'M9 15.5h6'],
  user: ['M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8z', 'M4.5 20c.8-3.6 3.8-6 7.5-6s6.7 2.4 7.5 6'],
  chat: ['M4.5 5.5h15v10h-9l-4 3.5v-3.5h-2z', 'M8 9.5h8', 'M8 12.5h5'],
  bell: ['M6.5 16.5V11a5.5 5.5 0 0 1 11 0v5.5l1.5 2h-14z', 'M10 20.5a2 2 0 0 0 4 0'],
  books: ['M4.5 4.5h4v15h-4z', 'M10 4.5h4v15h-4z', 'M15.3 5.6l3.6-1 2.6 13.9-3.6 1z'],
  grid: ['M4.5 4.5h6v6h-6z', 'M13.5 4.5h6v6h-6z', 'M4.5 13.5h6v6h-6z', 'M13.5 13.5h6v6h-6z'],
  print: ['M7 8.5V4h10v4.5', 'M7 17.5H4.5V9h15v8.5H17', 'M7 13.5h10v6.5H7z'],
  score: ['M4.5 19.5h15', 'M8 19.5v-6', 'M12 19.5V8', 'M16 19.5v-9.5'],
  growth: ['M4.5 18l5-5 3.5 2.5 6-7.5', 'M15 8h4.5v4.5'],
  school: ['M3.5 19.5V9l8.5-4 8.5 4v10.5', 'M3.5 19.5h17', 'M9.5 19.5v-5.5h5v5.5'],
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
