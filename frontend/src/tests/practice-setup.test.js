import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import PracticeSetup from '@/views/student/PracticeSetupView.vue'

const mocks = vi.hoisted(() => ({
  post: vi.fn(),
  push: vi.fn(),
  loadSubjects: vi.fn(),
  loadKps: vi.fn(),
  confirm: vi.fn(),
}))

vi.mock('@/api/http', () => ({ http: { post: mocks.post } }))
vi.mock('vue-router', () => ({ useRouter: () => ({ push: mocks.push }) }))
vi.mock('vant', () => ({ showConfirmDialog: mocks.confirm, showToast: vi.fn() }))
vi.mock('@/stores/catalog', () => ({
  useCatalogStore: () => ({
    subjects: [{ id: 1, name: '数学' }],
    loadSubjects: mocks.loadSubjects,
    loadKps: mocks.loadKps,
  }),
  kpOptions: (points) => points,
}))

let wrapper

beforeEach(() => {
  vi.resetAllMocks()
  mocks.loadKps.mockResolvedValue([])
  mocks.post.mockResolvedValue({ paperId: 17 })
  wrapper = mount(PracticeSetup)
})

afterEach(() => wrapper.unmount())

async function selectSubject() {
  await wrapper.find('select').setValue('1')
  await flushPromises()
}

async function startPractice() {
  await wrapper.find('button.btn--block').trigger('click')
  await flushPromises()
}

describe('自主练习题量与确认流程', () => {
  it.each([
    ['0', 1], ['1', 1], ['2', 2], ['25', 25],
    ['49', 49], ['50', 50], ['51', 50],
  ])('输入 %s 时按界面规则发送整数 %i', async (input, expected) => {
    await selectSubject()
    await wrapper.find('input[type=number]').setValue(input)
    await startPractice()
    expect(mocks.post).toHaveBeenCalledWith('/student/practice', {
      subjectId: 1, kpId: null, count: expected, allowFewer: false,
    })
    expect(mocks.push).toHaveBeenCalledWith('/student/practice/17')
  })

  it.each(['2.5', ''])('题量为（%s）时提示并阻止请求', async (input) => {
    await selectSubject()
    await wrapper.find('input[type=number]').setValue(input)
    await startPractice()
    expect(mocks.post).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('请输入 1~50 之间的整数题量')
  })

  it('未选科目时提示并阻止请求', async () => {
    await startPractice()
    expect(wrapper.text()).toContain('请选择科目')
    expect(mocks.post).not.toHaveBeenCalled()
  })

  it('题池不足且用户确认时带 allowFewer 重试', async () => {
    await selectSubject()
    mocks.post.mockRejectedValueOnce({ code: 'INSUFFICIENT_QUESTIONS', data: 3, message: '只有 3 道可用题' })
    mocks.confirm.mockResolvedValueOnce()
    await startPractice()
    expect(mocks.confirm).toHaveBeenCalledWith(expect.objectContaining({ confirmButtonText: '做 3 题' }))
    expect(mocks.post).toHaveBeenCalledTimes(2)
    expect(mocks.post).toHaveBeenLastCalledWith('/student/practice', expect.objectContaining({ allowFewer: true }))
  })

  it('题池不足且用户取消时不重试', async () => {
    await selectSubject()
    mocks.post.mockRejectedValueOnce({ code: 'INSUFFICIENT_QUESTIONS', data: 3, message: '只有 3 道可用题' })
    mocks.confirm.mockRejectedValueOnce(new Error('cancel'))
    await startPractice()
    expect(mocks.post).toHaveBeenCalledTimes(1)
    expect(mocks.push).not.toHaveBeenCalled()
  })
})
