import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const S = (name) => () => import(`@/views/student/${name}.vue`)
const T = (name) => () => import(`@/views/teacher/${name}.vue`)
const P = (name) => () => import(`@/views/parent/${name}.vue`)
const A = (name) => () => import(`@/views/admin/${name}.vue`)

const routes = [
  { path: '/', redirect: () => useAuthStore().homePath },
  { path: '/login', name: 'login', component: () => import('@/views/LoginView.vue'), meta: { public: true } },
  {
    path: '/student',
    component: () => import('@/layouts/StudentLayout.vue'),
    meta: { role: 'STUDENT' },
    children: [
      { path: '', name: 'student-home', component: S('HomeView'), meta: { tab: 'home' } },
      { path: 'wrong-book', component: S('WrongBookView'), meta: { tab: 'wrong' } },
      { path: 'tools', component: S('ToolsView'), meta: { tab: 'tools' } },
      { path: 'wrong-book/trash', component: S('WrongTrashView') },
      { path: 'wrong-book/print', component: () => import('@/views/WrongPrintView.vue') },
      { path: 'wrong-book/:id', component: S('WrongDetailView') },
      { path: 'practice', component: S('PracticeSetupView') },
      { path: 'practice/:id', component: S('PracticePaperView') },
      { path: 'plan', component: S('PlanView') },
      { path: 'plan/history', component: S('PlanHistoryView') },
      { path: 'plan/:id', component: S('PlanView') },
      { path: 'photo', component: S('PhotoEntryView') },
      { path: 'analysis', component: S('AnalysisView') },
      { path: 'assignments', component: S('AssignmentsView') },
      { path: 'assignments/:id', component: S('AssignmentView') },
      { path: 'classes', component: S('ClassesView') },
      { path: 'community', component: S('CommunityView') },
      { path: 'parents', component: S('ParentsView') },
      { path: 'notifications', component: () => import('@/views/NotificationsView.vue') },
      { path: 'account', component: () => import('@/views/AccountView.vue'), meta: { tab: 'me' } },
      { path: 'privacy', component: S('PrivacyView') },
      { path: 'qa', component: S('QaView') },
      { path: 'scores', component: S('ScoresView') },
      { path: 'growth', component: S('GrowthView') },
      { path: 'messages', component: S('MessagesView') },
      { path: 'messages/:id', component: S('ConversationView') },
    ],
  },
  {
    path: '/teacher',
    component: () => import('@/layouts/TeacherLayout.vue'),
    meta: { role: 'TEACHER' },
    children: [
      { path: '', redirect: '/teacher/classes' },
      { path: 'classes', component: T('ClassesView'), meta: { nav: 'classes' } },
      { path: 'classes/:clazzId/community', component: T('ClassCommunityView'), meta: { nav: 'classes' } },
      { path: 'papers', component: T('PapersView'), meta: { nav: 'papers' } },
      { path: 'papers/:id', component: T('PaperDetailView'), meta: { nav: 'papers' } },
      { path: 'exams', component: T('ExamScoresView'), meta: { nav: 'exams' } },
      { path: 'analytics', component: T('AnalyticsView'), meta: { nav: 'analytics' } },
      { path: 'classes/:clazzId/students/:studentId', component: T('StudentAnalyticsView'), meta: { nav: 'analytics' } },
      { path: 'questions', component: T('QuestionBankView'), meta: { nav: 'questions' } },
      { path: 'paper-scan', component: T('PaperScanView'), meta: { nav: 'questions' } },
      { path: 'tools', component: T('ToolsView'), meta: { nav: 'tools' } },
      { path: 'notifications', component: T('NotificationsView'), meta: { nav: 'notifications' } },
      { path: 'account', component: T('AccountView'), meta: { nav: 'account' } },
      { path: 'messages', component: T('MessagesView'), meta: { nav: 'messages' } },
    ],
  },
  {
    path: '/parent',
    component: () => import('@/layouts/ParentLayout.vue'),
    meta: { role: 'PARENT' },
    children: [
      { path: '', component: P('HomeView'), meta: { tab: 'children' } },
      { path: 'children/:id', component: P('ChildView') },
      { path: 'children/:id/print', component: () => import('@/views/WrongPrintView.vue') },
      { path: 'children/:id/reports/:reportId/print', component: P('ReportPrintView') },
      { path: 'bindings', component: P('BindingsView') },
      { path: 'messages', component: P('MessagesView'), meta: { tab: 'messages' } },
      { path: 'tools', component: P('ToolsView'), meta: { tab: 'tools' } },
      { path: 'messages/:id', component: P('ConversationView') },
      { path: 'account', component: () => import('@/views/AccountView.vue'), meta: { tab: 'me' } },
      { path: 'notifications', component: () => import('@/views/NotificationsView.vue') },
    ],
  },
  {
    path: '/admin',
    component: () => import('@/layouts/AdminLayout.vue'),
    meta: { role: 'ADMIN' },
    children: [
      { path: '', component: A('OverviewView'), meta: { nav: 'overview' } },
      { path: 'users', component: A('UsersView'), meta: { nav: 'users' } },
      { path: 'classes', component: A('ClassesView'), meta: { nav: 'classes' } },
      { path: 'audit', component: A('AuditView'), meta: { nav: 'audit' } },
      { path: 'knowledge', component: A('KnowledgeView'), meta: { nav: 'knowledge' } },
      { path: 'announcements', component: A('AnnouncementsView'), meta: { nav: 'announcements' } },
      { path: 'content', component: A('ContentView'), meta: { nav: 'content' } },
      { path: 'tools', component: A('ToolsView'), meta: { nav: 'tools' } },
    ],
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
