import { beforeEach, afterEach, describe, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { reactive } from 'vue'
import PlanView from '@/views/student/PlanView.vue'
import PlanHistory from '@/views/student/PlanHistoryView.vue'
import ReviewCard from '@/components/ReviewCard.vue'
import Notifications from '@/views/NotificationsView.vue'
import TeacherNotifications from '@/views/teacher/NotificationsView.vue'
import StudentAnalytics from '@/views/teacher/StudentAnalyticsView.vue'

const mocks = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn(), route: null, push: vi.fn(), replace: vi.fn() }))
vi.mock('@/api/http', () => ({ http: { get: mocks.get, post: mocks.post } }))
vi.mock('vue-router', () => ({ useRoute: () => mocks.route, useRouter: () => ({ push: mocks.push, replace: mocks.replace }) }))
vi.mock('vant', () => ({ showToast: vi.fn(), showConfirmDialog: vi.fn().mockResolvedValue() }))
vi.mock('element-plus', () => ({ ElMessage: { error: vi.fn(), success: vi.fn(), warning: vi.fn() } }))
vi.mock('@/stores/auth', () => ({ useAuthStore: () => ({ role: 'STUDENT' }) }))
vi.mock('@/stores/notifications', () => ({ useNotificationStore: () => ({ refresh: vi.fn() }) }))
vi.mock('@/components/ClassWrongTable.vue', () => ({ default: { template: '<div />' } }))
const task = { id: 7, kpId: 2, kpName: '根的判别式', planDate: '2026-11-16', taskType: 'REVIEW', questionCnt: 0, status: 0 }
const plan = { id: 1, period: '2026-W47', status: 1, statusText: '进行中', goal: '复习判别式', today: '2026-11-16', tasks: [task], totalTasks: 1, completedTasks: 0, completionRate: 0, deferredKps: [] }
const notice = { id: 9, type: 'SYSTEM', subType: 'PLAN_ADJUST', bizId: 1, read: true, title: '方案调整通知' }
const wrappers = []
const options = { global: { stubs: {
  RouterLink: { props: ['to'], template: '<a :data-to="typeof to === \'string\' ? to : JSON.stringify(to)"><slot /></a>' },
  MobilePage: { template: '<div><slot name="right"/><slot/></div>' },
  AppIcon: true, AuthImage: true, ResponsiveTable: true,
  AskAi: { props: ['target', 'initialText'], template: '<div class="ai-prompt">{{ initialText }}</div>' },
  VanPopup: { props: ['show'], template: '<div v-if="show"><slot /></div>' },
  VanDialog: { props: ['show'], emits: ['confirm'], template: '<div v-if="show"><slot/><button class="confirm" @click="$emit(\'confirm\')">记录</button></div>' },
  ElButton: { template: '<button><slot /></button>' }, ElPagination: true, ElTableColumn: true,
}, directives: { loading: () => {} } } }
function render(component, extra = {}) { const w = mount(component, { ...options, ...extra }); wrappers.push(w); return w }
beforeEach(() => { vi.clearAllMocks(); mocks.route = reactive({ params: {}, query: {}, hash: '', fullPath: '/student/plan' }); mocks.get.mockResolvedValue(plan) })
afterEach(() => { wrappers.splice(0).forEach(w => w.unmount()) })

describe('学习闭环页面', () => {
  it('历史方案按 ID 加载，结束后隐藏写操作', async () => {
    mocks.route.params.id = '1'
    mocks.get.mockResolvedValue({ ...plan, status: 2, statusText: '已完成' })
    const w = render(PlanView); await flushPromises()
    expect(mocks.get).toHaveBeenCalledWith('/student/plans/1')
    expect(w.text()).toContain('已完成')
    expect(w.text()).not.toContain('放弃这个方案')
    expect(w.text()).not.toContain('提交调整申请')
    expect(w.find('[data-to="/student/plan/history"]').exists()).toBe(true)
  })
  it('同一组件切换方案会重新加载，失败不展示旧方案或生成表单', async () => {
    const w = render(PlanView); await flushPromises()
    expect(w.text()).toContain('复习判别式')
    mocks.get.mockRejectedValueOnce(new Error('无权访问'))
    mocks.route.params.id = '2'; mocks.route.fullPath = '/student/plan/2'
    await flushPromises()
    expect(mocks.get).toHaveBeenLastCalledWith('/student/plans/2')
    expect(w.find('[role="alert"]').text()).toContain('无权访问')
    expect(w.text()).not.toContain('复习判别式')
    expect(w.text()).not.toContain('生成预览')
  })
  it('复习卡片显示个人例题、答案解析及带知识点的提问', async () => {
    mocks.get.mockResolvedValue({ kpId: 2, kpName: task.kpName, chapter: '一元二次方程', examples: [{ id: 3, stem: '判断根的情况', correctAnswer: '无实根', analysis: '判别式小于零', options: [] }] })
    const w = render(ReviewCard, { props: { task, canCheckin: true } }); await flushPromises()
    expect(mocks.get).toHaveBeenCalledWith('/student/plan-tasks/7/review')
    expect(w.text()).toContain('判别式小于零')
    expect(w.text()).toContain('无实根')
    expect(w.find('.ai-prompt').text()).toContain('根的判别式')
    await w.find('.finish').trigger('click')
    expect(w.emitted('checkin')).toHaveLength(1)
  })
  it('最后一次打卡保留已完成方案详情', async () => {
    mocks.get.mockImplementation(path => path.endsWith('/review') ? Promise.resolve({ kpId: 2, kpName: task.kpName, examples: [] }) : Promise.resolve(plan))
    const w = render(PlanView); await flushPromises()
    await w.findAll('button').find(b => b.text() === '看卡片').trigger('click'); await flushPromises()
    await w.find('.finish').trigger('click'); await flushPromises()
    mocks.post.mockResolvedValue({ planStatus: 2, taskStatus: 2 })
    mocks.get.mockResolvedValue({ ...plan, status: 2, statusText: '已完成', tasks: [{ ...task, status: 2 }] })
    await w.find('.confirm').trigger('click'); await flushPromises()
    expect(mocks.post).toHaveBeenCalledWith('/student/plan-tasks/7/checkin', expect.objectContaining({ doneCnt: 0 }))
    expect(mocks.get).toHaveBeenLastCalledWith('/student/plans/1')
    expect(w.text()).toContain('已完成')
    expect(w.text()).not.toContain('生成预览')
  })
  it('历史列表链接到对应方案', async () => {
    mocks.get.mockResolvedValue([{ ...plan, statusText: '已放弃' }])
    const w = render(PlanHistory); await flushPromises()
    expect(w.find('[data-to="/student/plan/1"]').text()).toContain('已放弃')
  })
  it('学生通知打开原方案', async () => {
    mocks.get.mockResolvedValue({ records: [notice], total: 1 })
    const w = render(Notifications); await flushPromises()
    await w.find('button.row').trigger('click'); await flushPromises()
    expect(mocks.push).toHaveBeenCalledWith('/student/plan/1')
  })
  it('教师通知通过后端解析目标并带上原方案 ID', async () => {
    mocks.get.mockImplementation(path => Promise.resolve(path === '/notifications' ? { records: [notice], total: 1 } : { clazzId: 4, studentId: 8, planId: 1 }))
    const w = render(TeacherNotifications); await flushPromises()
    await w.find('button.row').trigger('click'); await flushPromises()
    expect(mocks.get).toHaveBeenCalledWith('/teacher/plan-adjustments/1/target')
    expect(mocks.push).toHaveBeenCalledWith({ path: '/teacher/classes/4/students/8', query: { planId: 1 }, hash: '#plan-adjustment' })
  })
  it('教师可读旧申请，结束的方案不显示回复按钮', async () => {
    mocks.route.params = { clazzId: '4', studentId: '8' }; mocks.route.query.planId = '1'
    mocks.get.mockImplementation(path => Promise.resolve(path.endsWith('/analysis') ? { studentName: '测试学生', analysis: { weakPoints: [] } } : path.endsWith('/plan') ? { id: 1, status: 0, adjustRequest: '请减少题量' } : { name: '测试班' }))
    const w = render(StudentAnalytics); await flushPromises()
    expect(mocks.get).toHaveBeenCalledWith('/teacher/classes/4/students/8/plan', { planId: '1' })
    expect(w.text()).toContain('该方案已结束')
    expect(w.text()).not.toContain('回复学生')
  })
})
