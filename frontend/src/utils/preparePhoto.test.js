import { afterEach, describe, expect, it, vi } from 'vitest'
import { preparePhoto } from './preparePhoto'

const MB = 1024 * 1024

function photo(bytes, name = '题目.jpg', type = 'image/jpeg') {
  return new File([new Uint8Array(bytes)], name, { type })
}

function mockEncoder() {
  const context = { fillRect: vi.fn(), drawImage: vi.fn() }
  vi.stubGlobal('Image', class {
    naturalWidth = 4500
    naturalHeight = 3000
    async decode() {}
  })
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(context)
  vi.spyOn(HTMLCanvasElement.prototype, 'toBlob').mockImplementation((callback, type) => {
    callback(new Blob(['jpeg'], { type }))
  })
  return context
}

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

describe('拍照录题上传预处理', () => {
  it('小图保留原文件并拒绝其它扩展名', async () => {
    const file = photo(MB)
    expect(await preparePhoto(file)).toBe(file)
    await expect(preparePhoto(photo(8, '错误格式.gif'))).rejects.toThrow('不是支持的图片格式')
  })

  it('大图按原比例缩放，输出可被后端接收的 JPEG', async () => {
    const context = mockEncoder()
    const file = await preparePhoto(photo(12 * MB, '题目.png', 'image/png'))
    expect(file.name).toBe('题目.jpg')
    expect(file.type).toBe('image/jpeg')
    expect(file.size).toBeLessThan(10 * MB)
    expect(context.drawImage).toHaveBeenCalledWith(expect.anything(), 0, 0, 3000, 2000)
  })

  it('解码失败时保留可上传的原图；超限则给出文件名和处理提示', async () => {
    vi.stubGlobal('Image', class {
      async decode() { throw new Error('decode failed') }
    })
    const file = photo(6 * MB)
    expect(await preparePhoto(file)).toBe(file)
    await expect(preparePhoto(photo(11 * MB))).rejects.toThrow('「题目.jpg」未能压缩到 10 MB')
  })
})
