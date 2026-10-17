/**
 * 提交批次号。crypto.randomUUID 只在安全来源（https / localhost）可用，
 * 手机通过局域网 IP 访问开发服务器时不可用，退回到 getRandomValues 拼一个。
 */
export function batchId() {
  if (window.crypto?.randomUUID) return window.crypto.randomUUID()
  const b = new Uint8Array(16)
  window.crypto.getRandomValues(b)
  return Array.from(b, (x) => x.toString(16).padStart(2, '0')).join('')
}
