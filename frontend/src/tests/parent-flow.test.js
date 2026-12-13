import { beforeEach, afterEach, describe, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { reactive } from 'vue'
import ParentHome from '@/views/parent/HomeView.vue'
import ParentMessages from '@/views/parent/MessagesView.vue'
import ParentBindings from '@/views/parent/BindingsView.vue'
import ParentChild from '@/views/parent/ChildView.vue'

const mocks = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  put: vi.fn(),
  del: vi.fn(),
  route: null,
  push: vi.fn(),
  replace: vi.fn(),
  refresh: vi.fn(),
  refreshMessages: vi.fn(),
}))

vi.mock('@/api/http', () => ({ http: { get: mocks.get, post: mocks.post, put: mocks.put, del: mocks.del } }))
vi.mock('vue-router', () => ({ useRoute: () => mocks.route, useRouter: () => ({ push: mocks.push, replace: mocks.replace }) }))
vi.mock('vant', () => ({ showToast: vi.fn(), showConfirmDialog: vi.fn().mockResolvedValue() }))
vi.mock('@/stores/auth', () => ({ useAuthStore: () => ({ user: { nickname: '王妈妈' }, clear: vi.fn() }) }))
vi.mock('@/stores/notifications', () => ({
  useNotificationStore: () => ({ messages: 2, refresh: mocks.refresh, refreshMessages: mocks.refreshMessages }),
}))

const wrappers = []
const options = {
  global: {
    stubs: {
      RouterLink: {
        props: ['to'],
        template: '<a :data-to="typeof to === \'string\' ? to : JSON.stringify(to)"><slot /></a>',
      },
      MobilePage: { template: '<div><slot name="right"/><slot/></div>' },
      AppIcon: true,
      BellButton: { template: '<span class="bell" />' },
      QaAnswer: true,
      PlanOversight: true,
      VanActionSheet: true,
    },
    directives: { ink: () => {}, loading: () => {} },
  },
}

function render(component) {
  const w = mount(component, options)
  wrappers.push(w)
  return w
}

const childOverview = {
  studentId: 5,
  realName: '小明',
  nickname: '小明',
  grade: '初一',
  relation: '母亲',
  plan: { statusText: '进行中', completedTasks: 2, totalTasks: 5, completionRate: 40 },
  weak: { count: 3, topKpName: '一元二次方程', topMastery: 55 },
  latestReport: { generatedAt: '2026-11-16 08:00:00', wrongTotal: 4 },
}

beforeEach(() => {
  vi.clearAllMocks()
  mocks.route = reactive({ params: {}, query: {}, hash: '', fullPath: '/parent' })
})

afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
})

describe('家长端 - 首页', () => {
  it('首次请求未返回时显示加载占位，不出现空白页', () => {
    mocks.get.mockImplementation(() => new Promise(() => {}))
    const w = render(ParentHome)
    expect(w.text()).toContain('加载中…')
  })

  it('加载成功后显示孩子概况与方案完成度', async () => {
    mocks.get.mockResolvedValue([childOverview])
    const w = render(ParentHome)
    await flushPromises()
    expect(w.text()).toContain('小明')
    expect(w.text()).toContain('40%')
    expect(w.text()).toContain('一元二次方程')
    expect(w.text()).not.toContain('加载中…')
  })

  it('加载失败显示错误并可重试，重试成功后恢复正常', async () => {
    mocks.get.mockRejectedValueOnce(new Error('网络异常'))
    const w = render(ParentHome)
    await flushPromises()
    expect(w.text()).toContain('网络异常')

    mocks.get.mockResolvedValue([childOverview])
    const retry = w.findAll('button').find((b) => b.text() === '重试')
    expect(retry).toBeTruthy()
    await retry.trigger('click')
    await flushPromises()

    expect(mocks.get).toHaveBeenCalledTimes(2)
    expect(w.text()).not.toContain('网络异常')
    expect(w.text()).toContain('小明')
  })

  it('没有绑定孩子时提示并给出绑定入口', async () => {
    mocks.get.mockResolvedValue([])
    const w = render(ParentHome)
    await flushPromises()
    expect(w.text()).toContain('还没有绑定孩子')
    expect(w.find('[data-to="/parent/bindings"]').exists()).toBe(true)
  })
})

describe('家长端 - 老师消息', () => {
  it('没有会话时显示空状态提示', async () => {
    mocks.get.mockResolvedValue([])
    const w = render(ParentMessages)
    await flushPromises()
    expect(w.text()).toContain('还没有和老师的消息')
    expect(w.text()).not.toContain('加载中…')
  })

  it('加载失败后重试可恢复列表', async () => {
    mocks.get.mockRejectedValueOnce(new Error('服务器忙'))
    const w = render(ParentMessages)
    await flushPromises()
    expect(w.text()).toContain('服务器忙')

    mocks.get.mockResolvedValue([])
    const retry = w.findAll('button').find((b) => b.text() === '重试')
    await retry.trigger('click')
    await flushPromises()

    expect(w.text()).not.toContain('服务器忙')
    expect(w.text()).toContain('还没有和老师的消息')
  })
})

describe('家长端 - 绑定孩子', () => {
  it('加载失败后重试可恢复已绑定列表', async () => {
    mocks.get.mockRejectedValueOnce(new Error('加载绑定失败'))
    const w = render(ParentBindings)
    await flushPromises()
    expect(w.text()).toContain('加载绑定失败')

    mocks.get.mockResolvedValue([
      {
        id: 1,
        status: 'BOUND',
        studentId: 5,
        realName: '小明',
        nickname: '小明',
        grade: '初一',
        relation: '母亲',
        boundAt: '2026-11-01 10:00:00',
        maskedPhone: '138****0001',
      },
    ])
    const retry = w.findAll('button').find((b) => b.text() === '重试')
    await retry.trigger('click')
    await flushPromises()

    expect(w.text()).not.toContain('加载绑定失败')
    expect(w.text()).toContain('小明')
  })
})

describe('家长端 - 孩子学情', () => {
  it('某个标签加载失败后可重试，成功后渲染内容', async () => {
    mocks.route.params.id = '5'
    let planFails = true
    mocks.get.mockImplementation((path) => {
      if (path.endsWith('/visibility')) return Promise.resolve({ plan: true, report: true, wrong: true, qa: true })
      if (path.endsWith('/plan')) {
        return planFails
          ? Promise.reject(new Error('方案加载失败'))
          : Promise.resolve({
              period: '2026-W47',
              dailyMinutes: 20,
              goal: '复习一元二次方程',
              completedTasks: 1,
              totalTasks: 4,
              completionRate: 25,
              tasks: [],
            })
      }
      return Promise.resolve([])
    })

    const w = render(ParentChild)
    await flushPromises()
    expect(w.text()).toContain('方案加载失败')

    planFails = false
    const retry = w.findAll('button').find((b) => b.text() === '重试')
    expect(retry).toBeTruthy()
    await retry.trigger('click')
    await flushPromises()

    expect(w.text()).not.toContain('方案加载失败')
    expect(w.text()).toContain('复习一元二次方程')
  })
})
