const ACCEPTED_TYPES = new Set(['image/png', 'image/jpeg', 'image/webp'])
const MAX_SOURCE_BYTES = 2 * 1024 * 1024
const MAX_DECODED_BYTES = 96 * 1024
const ICON_SIZE = 128
const DATA_URL_PREFIX = 'data:image/png;base64,'

/** 计算 PNG Data URL 解码后的大致字节数。 */
function estimateBase64Bytes(dataUrl: string): number {
  const payload = dataUrl.slice(DATA_URL_PREFIX.length)
  const padding = payload.endsWith('==') ? 2 : payload.endsWith('=') ? 1 : 0
  return Math.floor((payload.length * 3) / 4) - padding
}

function loadImageElement(file: File): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const objectUrl = URL.createObjectURL(file)
    const img = new Image()
    img.onload = () => {
      URL.revokeObjectURL(objectUrl)
      resolve(img)
    }
    img.onerror = () => {
      URL.revokeObjectURL(objectUrl)
      reject(new Error('图片读取失败，请更换有效图片。'))
    }
    img.src = objectUrl
  })
}

/**
 * 校验并转换用户上传的领域图标：
 * 仅接受 PNG/JPEG/WebP 且不超过 2 MB；等比缩放到 128×128 透明画布并导出 PNG。
 */
export async function convertCategoryIconFile(file: File): Promise<string> {
  if (!ACCEPTED_TYPES.has(file.type)) {
    throw new Error('仅支持 PNG、JPEG 或 WebP 格式的图片。')
  }
  if (file.size === 0 || file.size > MAX_SOURCE_BYTES) {
    throw new Error('原图片大小需在 0 至 2 MB 之间。')
  }

  const img = await loadImageElement(file)
  const width = img.naturalWidth || img.width
  const height = img.naturalHeight || img.height
  if (!width || !height) {
    throw new Error('无法读取图片尺寸，请更换其他图片。')
  }

  const canvas = document.createElement('canvas')
  canvas.width = ICON_SIZE
  canvas.height = ICON_SIZE
  const ctx = canvas.getContext('2d')
  if (!ctx) {
    throw new Error('当前浏览器不支持图片处理。')
  }

  ctx.clearRect(0, 0, ICON_SIZE, ICON_SIZE)
  const scale = Math.min(ICON_SIZE / width, ICON_SIZE / height)
  const drawWidth = width * scale
  const drawHeight = height * scale
  const offsetX = (ICON_SIZE - drawWidth) / 2
  const offsetY = (ICON_SIZE - drawHeight) / 2
  ctx.drawImage(img, offsetX, offsetY, drawWidth, drawHeight)

  const dataUrl = canvas.toDataURL('image/png')
  if (!dataUrl.startsWith(DATA_URL_PREFIX)) {
    throw new Error('图标转换失败，请重试。')
  }
  if (estimateBase64Bytes(dataUrl) > MAX_DECODED_BYTES) {
    throw new Error('转换后的图标超过 96 KB，请换用更简洁的图片。')
  }
  return dataUrl
}