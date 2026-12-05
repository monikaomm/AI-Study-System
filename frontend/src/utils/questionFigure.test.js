import { afterEach, describe, expect, it, vi } from 'vitest'
import { cropQuestionFigure, questionImportForm } from './questionFigure'

afterEach(() => vi.restoreAllMocks())

describe('试卷题图裁剪', () => {
  it('从原图读取对应像素，保持裁剪后的长宽比，并生成 JPEG', async () => {
    const image = { naturalWidth: 4000, naturalHeight: 2400 }
    const context = { fillRect: vi.fn(), drawImage: vi.fn() }
    const canvas = {
      getContext: () => context,
      toBlob: (callback) => callback(new Blob(['image bytes'], { type: 'image/jpeg' })),
    }
    vi.spyOn(document, 'createElement').mockReturnValue(canvas)
    const crop = await cropQuestionFigure(image, { left: 0.25, top: 0.25, right: 0.75, bottom: 0.75 })
    expect(context.drawImage).toHaveBeenCalledWith(image, 1000, 600, 2000, 1200, 0, 0, 1800, 1080)
    expect(crop).toMatchObject({ name: 'question-figure.jpg', type: 'image/jpeg' })
  })

  it('拖动距离太小时保留裁剪弹窗，不生成图片', async () => {
    await expect(cropQuestionFigure({ naturalWidth: 300, naturalHeight: 400 },
      { left: 0.5, right: 0.5, top: 0.4, bottom: 0.6 })).rejects.toThrow('选区太小')
  })

  it('把图片与对应导入行一起发送，无图的行保持原样', async () => {
    const figure = new File(['figure'], 'figure.jpg', { type: 'image/jpeg' })
    const form = questionImportForm([{ stem: '没有图' }, { stem: '有图' }], [undefined, figure])
    expect(form.get('figure_0')).toBeNull()
    expect(form.get('figure_1')).toMatchObject({ name: 'figure.jpg', type: 'image/jpeg' })
    expect(JSON.parse(await form.get('items').text())).toEqual([
      { stem: '没有图' }, { stem: '有图', imagePart: 'figure_1' },
    ])
  })
})
