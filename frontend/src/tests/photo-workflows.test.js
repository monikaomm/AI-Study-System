import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import Scan from '@/views/teacher/PaperScanView.vue'
import Entry from '@/views/student/PhotoEntryView.vue'
import Qa from '@/views/student/QaView.vue'

const api = vi.hoisted(() => ({ get: vi.fn(), upload: vi.fn(), post: vi.fn(), push: vi.fn() }))
vi.mock('@/api/http', () => ({ http: api }))
vi.mock('vue-router', () => ({ useRouter: () => api }))
vi.mock('@/utils/confirm', () => ({ withConfirm: fn => fn(false) }))
vi.mock('@/stores/catalog', () => ({
  useCatalogStore: () => ({
    subjects: [{ id: 1, name: '数学' }, { id: 2, name: '物理' }],
    loadSubjects() { return Promise.resolve(this.subjects) },
    loadKps: async id => [{ id, label: id === 1 ? '函数' : '重力' }],
  }),
  kpOptions: list => list,
}))
let wrapper
const pick = async () => {
  const input = wrapper.get('input[type=file]')
  Object.defineProperty(input.element, 'files', {
    configurable: true, value: [new File(['test'], 'page.jpg', { type: 'image/jpeg' })],
  })
  await input.trigger('change')
  await flushPromises()
}
const open = async component => {
  wrapper = mount(component, { global: { stubs: {
    MobilePage: { template: '<main><slot /></main>' }, QaAnswer: true, AskAi: true,
  } } })
  await flushPromises()
}
const questions = n => Array.from({ length: n }, (_, i) => ({
  stem: '题目' + i, answer: '答案', kpName: '函数',
}))
beforeEach(() => {
  vi.resetAllMocks()
  api.get.mockImplementation(async url => {
    if (url === '/teacher/classes') return [{ id: 9, name: '一班', subjectId: 1 }, { id: 10, name: '二班', subjectId: 2 }]
    if (url.endsWith('/drafts')) return [1, 2].map(draftId => ({ draftId, subjectId: 1, stem: '（例题）' + draftId }))
    if (url === '/student/qa') return { records: [], total: 0 }
    return {}
  })
  api.upload.mockResolvedValue({ questions: questions(1) })
})
afterEach(() => {
  wrapper?.unmount()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('拍照工作流', () => {
  it('保留全角括号题干和下一张的本地修改', async () => {
    await open(Entry)
    api.post.mockResolvedValue({ id: 123 })
    const fields = wrapper.findAll('textarea')
    expect(fields[0].element.value).toBe('（例题）1')
    await fields[1].setValue('手工修订')
    await wrapper.get('.draft button').trigger('click')
    await flushPromises()
    expect(api.post).toHaveBeenCalledTimes(1)
    expect(api.push).not.toHaveBeenCalled()
    expect(wrapper.get('textarea').element.value).toBe('手工修订')
  })
  it('切换班级同步科目并清除原知识点', async () => {
    await open(Scan)
    await pick()
    expect(wrapper.get('.kp').element.value).toBe('1')
    await wrapper.get('.setup select').setValue('10')
    await flushPromises()
    expect(wrapper.findAll('.setup select')[1].element.value).toBe('2')
    expect(wrapper.get('.kp').element.selectedIndex).toBe(0)
    expect(wrapper.get('.kp').text()).toContain('重力')
  })
  it('更换试卷失败时保留旧卷及题目', async () => {
    await open(Scan)
    await pick()
    const preview = wrapper.get('.thumb').attributes('src')
    vi.stubGlobal('confirm', () => true)
    api.upload.mockRejectedValueOnce(new Error('网络中断'))
    await pick()
    expect(wrapper.get('.thumb').attributes('src')).toBe(preview)
    expect(wrapper.findAll('.draft')).toHaveLength(1)
    expect(wrapper.text()).toContain('网络中断')
  })
  it('拆分保留两位题号和小数', async () => {
    await open(Scan)
    await pick()
    await wrapper.get('.draft textarea').setValue('12. 圆周率约为 3.14\n13. 求面积')
    await wrapper.findAll('button').find(b => b.text() === '拆分').trigger('click')
    expect(wrapper.findAll('.draft').map(d => d.get('textarea').element.value))
      .toEqual(['12. 圆周率约为 3.14', '13. 求面积'])
  })
  it('31 题只导入前 30 题，留在原页面核对最后一题', async () => {
    api.upload.mockResolvedValue({ questions: questions(31) })
    api.post.mockResolvedValue(questions(30))
    await open(Scan)
    await pick()
    expect(wrapper.get('.submit-bar button').element.disabled).toBe(true)
    await wrapper.get('.bar-actions button').trigger('click')
    await wrapper.get('.submit-bar button').trigger('click')
    await flushPromises()
    expect(api.post.mock.calls[0][1]).toHaveLength(30)
    expect(wrapper.findAll('.draft')).toHaveLength(1)
    expect(api.push).not.toHaveBeenCalled()
  })
  it('答疑记录格式异常时仍可拍题并重新加载记录', async () => {
    api.get.mockResolvedValueOnce([])
    await open(Qa)
    expect(wrapper.get('[role=alert]').text()).toContain('格式异常')
    expect(wrapper.get('.file-control').element.disabled).toBe(false)
    await wrapper.get('[role=alert] button').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('还没有提过问题')
  })
  it('拍题问答只提交一次，失败后保留图片与问题', async () => {
    await open(Qa)
    await pick()
    await wrapper.get('.photo-input').setValue('怎么解')
    api.upload.mockRejectedValueOnce(new Error('稍后重试'))
    const button = wrapper.get('.ask-btn')
    await Promise.all([button.trigger('click'), button.trigger('click')])
    await flushPromises()
    expect(api.upload).toHaveBeenCalledTimes(1)
    expect(api.upload.mock.calls[0][1].get('askText')).toBe('怎么解')
    expect(wrapper.find('.photo-preview').exists()).toBe(true)
    expect(wrapper.get('.photo-input').element.value).toBe('怎么解')
  })
})
