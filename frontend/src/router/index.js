import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const routes = [
  { path: '/', redirect: () => useAuthStore().homePath },
  { path: '/login', name: 'login', component: () => import('@/views/LoginView.vue'), meta: { public: true } },
  {
    path: '/student',
    component: () => import('@/layouts/StudentLayout.vue'),
    meta: { role: 'STUDENT' },
    children: [
      { path: '', name: 'student-home', component: () => import('@/views/student/HomeView.vue'), meta: { tab: 'home' } },
      { path: 'wrong-book', name: 'wrong-book', component: () => import('@/views/PendingView.vue'), meta: { tab: 'wrong', title: '错题本' } },
      { path: 'practice', name: 'practice', component: () => import('@/views/PendingView.vue'), meta: { tab: 'practice', title: '练习' } },
      { path: 'plan', name: 'plan', component: () => import('@/views/PendingView.vue'), meta: { tab: 'plan', title: '学习方案' } },
      { path: 'photo', name: 'photo-entry', component: () => import('@/views/PendingView.vue'), meta: { title: '拍照录题' } },
      { path: 'analysis', name: 'analysis', component: () => import('@/views/PendingView.vue'), meta: { title: '弱项分析' } },
      { path: 'assignments/:id', name: 'assignment', component: () => import('@/views/PendingView.vue'), meta: { title: '作业' } },
      { path: 'wrong-book/:id', name: 'wrong-detail', component: () => import('@/views/PendingView.vue'), meta: { title: '错题详情' } },
    ],
  },
  {
    path: '/teacher',
    meta: { role: 'TEACHER' },
    component: () => import('@/views/PendingView.vue'),
  },
  {
    path: '/parent',
    meta: { role: 'PARENT' },
    component: () => import('@/views/PendingView.vue'),
  },
  { path: '/:pathMatch(.*)*', redirect: '/' },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: (to, from, saved) => saved || { top: 0 },
})

/** 未登录去登录页（记住原目标）；角色不对回到自己的首页 */
router.beforeEach((to) => {
  const auth = useAuthStore()
  if (to.meta.public) {
    if (to.name === 'login' && auth.loggedIn) return auth.homePath
    return true
  }
  if (!auth.loggedIn) {
    return { name: 'login', query: to.fullPath !== '/' ? { redirect: to.fullPath } : {} }
  }
  const role = to.matched.find((r) => r.meta.role)?.meta.role
  if (role && role !== auth.role) return auth.homePath
  return true
})

export default router
