import axios from 'axios'

const STORAGE_KEY = 'knowledge-interview-api-key'
const VERIFIED_AT_KEY = 'knowledge-interview-api-key-verified-at'

export function getApiKey(): string {
  return localStorage.getItem(STORAGE_KEY) || ''
}

export function getApiKeyVerifiedAt(): string | null {
  return localStorage.getItem(VERIFIED_AT_KEY)
}

export function touchApiKeyVerifiedAt(verifiedAt = new Date().toISOString()): string {
  localStorage.setItem(VERIFIED_AT_KEY, verifiedAt)
  return verifiedAt
}

export function saveApiKey(key: string): void {
  localStorage.setItem(STORAGE_KEY, key.trim())
  touchApiKeyVerifiedAt()
}

export function clearApiKey(): void {
  localStorage.removeItem(STORAGE_KEY)
  localStorage.removeItem(VERIFIED_AT_KEY)
}

/** 脱敏展示已保存的 API Key，避免界面暴露完整明文。 */
export function maskApiKey(key: string): string {
  const trimmed = key.trim()
  if (!trimmed) return ''
  if (trimmed.length <= 4) return '••••'
  if (trimmed.length <= 8) return `${trimmed.slice(0, 2)}••••${trimmed.slice(-2)}`
  return `${trimmed.slice(0, 4)}••••${trimmed.slice(-4)}`
}

/** 独立验证，不触发业务接口的 401 自动跳转拦截器。 */
export async function verifyApiKey(key: string): Promise<void> {
  await axios.get(`${import.meta.env.BASE_URL}api/categories`, {
    headers: { Authorization: `Bearer ${key}` },
    timeout: 10000,
  })
}