import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import QuestionFigureCropper from './QuestionFigureCropper.vue'
import { cropQuestionFigure } from '@/utils/questionFigure'

vi.mock('@/utils/questionFigure', () => ({ cropQuestionFigure: vi.fn() }))

afterEach(() => {
  vi.restoreAllMocks()
  vi.clearAllMocks()
})

describe('从试卷框选题图', () => {
  it('可选原卷页面，并按同一坐标系把框选区域添加到草稿', async () => {
    vi.spyOn(HTMLDialogElement.prototype, 'showModal').mockImplementation(() => {})
    const wrapper = mount(QuestionFigureCropper, { props: { pages: ['first.jpg', 'second.jpg'], initialPage: 1 } })
    const img = wrapper.get('img')
    expect(img.attributes('src')).toBe('second.jpg')
    vi.spyOn(img.element, 'getBoundingClientRect').mockReturnValue({ left: 100, top: 50, width: 400, height: 500 })
    await img.trigger('load')
    const stage = wrapper.get('.crop-stage')
    stage.element.setPointerCapture = vi.fn()
    await stage.trigger('pointerdown', { button: 0, pointerId: 1, clientX: 200, clientY: 150, pointerType: 'mouse' })
    await stage.trigger('pointerup', { button: 0, pointerId: 1, clientX: 400, clientY: 350, pointerType: 'mouse' })

    const file = new File(['jpeg'], 'figure.jpg', { type: 'image/jpeg' })
    cropQuestionFigure.mockResolvedValue(file)
    await wrapper.get('.crop-actions .btn:last-child').trigger('click')
    await flushPromises()
    expect(cropQuestionFigure).toHaveBeenCalledWith(img.element, { left: 0.25, top: 0.2, right: 0.75, bottom: 0.6 })
    expect(wrapper.emitted('apply')).toEqual([[{ file, page: 1 }]])
    wrapper.unmount()
  })
})
