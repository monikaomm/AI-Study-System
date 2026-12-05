const MAX_SIDE = 1800

/** Bounds are fractions of the actual displayed image, independent of zoom or page size. */
export async function cropQuestionFigure(image, bounds) {
  const { naturalWidth: imageWidth, naturalHeight: imageHeight } = image
  const left = Math.floor(bounds.left * imageWidth)
  const top = Math.floor(bounds.top * imageHeight)
  const width = Math.ceil(bounds.right * imageWidth) - left
  const height = Math.ceil(bounds.bottom * imageHeight) - top
  if (width < 8 || height < 8) throw new Error('选区太小，请重新框选')

  const scale = Math.min(1, MAX_SIDE / Math.max(width, height))
  const canvas = document.createElement('canvas')
  canvas.width = Math.round(width * scale)
  canvas.height = Math.round(height * scale)
  const context = canvas.getContext('2d', { alpha: false })
  if (!context) throw new Error('当前浏览器无法裁剪图片')
  context.fillStyle = '#fff'
  context.fillRect(0, 0, canvas.width, canvas.height)
  context.drawImage(image, left, top, width, height, 0, 0, canvas.width, canvas.height)
  const imageBlob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.92))
  if (!imageBlob?.size) throw new Error('裁剪失败，请重新选择区域')
  return new File([imageBlob], 'question-figure.jpg', { type: imageBlob.type })
}

/** Only crops for checked drafts are sent, in the same request as their confirmed text. */
export function questionImportForm(items, figures) {
  const form = new FormData()
  const rows = items.map((item, i) => {
    const figure = figures[i]
    if (!figure) return item
    const imagePart = 'figure_' + i
    form.append(imagePart, figure)
    return { ...item, imagePart }
  })
  form.append('items', new Blob([JSON.stringify(rows)], { type: 'application/json' }))
  return form
}
