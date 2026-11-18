const MAX_UPLOAD_BYTES = 10 * 1024 * 1024
const COMPRESS_FROM_BYTES = 4 * 1024 * 1024
const MAX_PHOTO_EDGE = 3000

export async function preparePhoto(file) {
  if (!/\.(jpe?g|png|webp)$/i.test(file.name)) {
    throw new Error(`「${file.name}」不是支持的图片格式，请选择 JPG、PNG 或 WebP`)
  }
  if (file.size <= COMPRESS_FROM_BYTES) return file

  const url = URL.createObjectURL(file)
  try {
    const image = new Image()
    image.src = url
    await image.decode()
    const canvas = document.createElement('canvas')
    const context = canvas.getContext('2d', { alpha: false })
    if (!context) throw new Error('No canvas context')

    let scale = Math.min(1, MAX_PHOTO_EDGE / Math.max(image.naturalWidth, image.naturalHeight))
    for (const quality of [0.9, 0.85, 0.8, 0.75]) {
      canvas.width = Math.max(1, Math.round(image.naturalWidth * scale))
      canvas.height = Math.max(1, Math.round(image.naturalHeight * scale))
      context.fillStyle = '#fff'
      context.fillRect(0, 0, canvas.width, canvas.height)
      context.drawImage(image, 0, 0, canvas.width, canvas.height)
      const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', quality))
      if (blob?.type === 'image/jpeg' && blob.size > 0 && blob.size <= MAX_UPLOAD_BYTES) {
        if (blob.size >= file.size) return file
        return new File([blob], file.name.replace(/\.[^.]+$/, '.jpg'), { type: blob.type, lastModified: file.lastModified })
      }
      scale *= 0.75
    }
  } catch {
    // 压缩不可用时，仍允许上传满足服务端大小限制的原图。
  } finally {
    URL.revokeObjectURL(url)
  }
  if (file.size <= MAX_UPLOAD_BYTES) return file
  throw new Error(`「${file.name}」未能压缩到 10 MB 以内，请缩小图片后重试`)
}
