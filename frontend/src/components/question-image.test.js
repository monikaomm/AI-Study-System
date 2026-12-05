import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { setToken } from '@/api/http'
import AnswerSheet from '@/components/AnswerSheet.vue'
import ResultSheet from '@/components/ResultSheet.vue'

const withFigure = { questionId: 12, seq: 1, type: 'FILL', stem: '根据图形填空', imageUrl: '/api/question-images/12', score: 10 }
const textOnly = { questionId: 13, seq: 2, type: 'FILL', stem: '计算结果', score: 10 }

afterEach(() => {
  setToken(null)
  vi.unstubAllGlobals()
})

describe('作答与结果中的题图', () => {
  it.each([
    [AnswerSheet, { questions: [withFigure, textOnly] }],
    [ResultSheet, {
      result: {
        score: 20, totalScore: 20, correctCount: 2, wrongCount: 0,
        items: [withFigure, textOnly].map((q) => ({ ...q, verdict: 'CORRECT', fullScore: 10, yourAnswer: '4' })),
      },
    }],
  ])('用登录凭据取得配图且正常显示无图题', async (component, props) => {
    setToken('student-token')
    const fetch = vi.fn().mockResolvedValue({ ok: true, status: 200, blob: async () => new Blob(['figure']) })
    vi.stubGlobal('fetch', fetch)
    const wrapper = mount(component, { props })
    try {
      await flushPromises()
      expect(fetch).toHaveBeenCalledExactlyOnceWith(withFigure.imageUrl, { headers: { Authorization: 'Bearer student-token' } })
      const images = wrapper.findAll('img')
      expect(images).toHaveLength(1)
      expect(images[0].attributes('alt')).toBe('第 1 题题图')
      expect(images[0].attributes('src')).toMatch(/^blob:/)
      expect(wrapper.text()).toContain(textOnly.stem)
    } finally {
      wrapper.unmount()
    }
  })
})
