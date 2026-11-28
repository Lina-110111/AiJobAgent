/**
 * 【A-1 提速 · 头像 / 简历缩略图压缩】
 *
 * 浏览器端用 canvas 按限定宽度等比重绘，再按 JPEG 质量重新编码，
 * 生成体积更小的缩略图后再上传；列表 / 档案页只渲染缩略图，不加载原始大图。
 * PDF / Word 等文档不在前端做图片压缩，交由后端结构化解析。
 */

export interface CompressResult {
  /** 压缩后可上传的文件 */
  file: File
  /** 缩略图宽度 */
  width: number
  /** 缩略图高度 */
  height: number
  /** 压缩前体积（KB） */
  originalKB: number
  /** 压缩后体积（KB） */
  compressedKB: number
  /** 缩略图预览地址（dataURL） */
  dataUrl: string
}

function readAsDataURL(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result))
    reader.onerror = () => reject(reader.error)
    reader.readAsDataURL(file)
  })
}

function loadImage(dataUrl: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image()
    img.onload = () => resolve(img)
    img.onerror = () => reject(new Error('图片加载失败'))
    img.src = dataUrl
  })
}

/**
 * 压缩图片。
 * @param file 原始图片文件
 * @param maxWidth 缩略图最大宽度，默认 400
 * @param quality JPEG 重编码质量，默认 0.7
 */
export async function compressImage(
  file: File,
  maxWidth = 400,
  quality = 0.7
): Promise<CompressResult> {
  const originalKB = file.size / 1024
  const dataUrl = await readAsDataURL(file)
  const img = await loadImage(dataUrl)

  const scale = Math.min(1, maxWidth / img.width)
  const width = Math.round(img.width * scale)
  const height = Math.round(img.height * scale)

  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = height
  const ctx = canvas.getContext('2d')
  if (!ctx) throw new Error('Canvas 初始化失败')
  ctx.drawImage(img, 0, 0, width, height)

  const blob = await new Promise<Blob | null>((resolve) =>
    canvas.toBlob(resolve, 'image/jpeg', quality)
  )
  if (!blob) throw new Error('图片压缩失败')

  const compressedName = file.name.replace(/\.\w+$/, '') + '-thumb.jpg'
  const compressedFile = new File([blob], compressedName, { type: 'image/jpeg' })

  return {
    file: compressedFile,
    width,
    height,
    originalKB,
    compressedKB: compressedFile.size / 1024,
    dataUrl: canvas.toDataURL('image/jpeg', quality)
  }
}

/** 格式化体积，保留一位小数 */
export function formatKB(kb: number): string {
  return kb.toFixed(1) + ' KB'
}
