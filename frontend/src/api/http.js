/**
 * 后端约定：响应体 {code, message, data}；HTTP 状态码表示类别。
 *   401 → 登录失效：清掉登录态，跳登录页并记住原目标路由
 *   403 → 无权访问：直接报错，不重试
 *   409 → 有的需要用户确认后带参数重试（如 INSUFFICIENT_QUESTIONS、CONFIRM_REQUIRED），交给页面按 code 处理
 */

export class ApiError extends Error {
  constructor(status, code, message, data) {
    super(message)
    this.status = status
    this.code = code
    this.data = data
  }
}

const TOKEN_KEY = 'sp.token'
let onUnauthorized = () => {}

export function setUnauthorizedHandler(fn) {
  onUnauthorized = fn
}

export function getToken() {
  try {
    return localStorage.getItem(TOKEN_KEY)
  } catch {
    return null
  }
}

export function setToken(token) {
  try {
    if (token) localStorage.setItem(TOKEN_KEY, token)
    else localStorage.removeItem(TOKEN_KEY)
  } catch {
    // 隐私模式等情况下存不了，就只在本次会话内有效
  }
}

/** 有 token 才带 Authorization，避免发出 "Bearer null" */
function authHeaders() {
  const token = getToken()
  return token ? { Authorization: 'Bearer ' + token } : {}
}

function buildUrl(path, query) {
  const url = new URL('/api' + path, window.location.origin)
  if (query) {
    for (const [k, v] of Object.entries(query)) {
      if (v !== undefined && v !== null && v !== '') url.searchParams.set(k, v)
    }
  }
  return url.pathname + url.search
}

async function request(method, path, { body, query, form } = {}) {
  const headers = {}
  Object.assign(headers, authHeaders())
  let payload
  if (form) {
    payload = form // FormData：让浏览器自己设置 multipart 边界
  } else if (body !== undefined) {
    headers['Content-Type'] = 'application/json'
    payload = JSON.stringify(body)
  }

  let res
  try {
    res = await fetch(buildUrl(path, query), { method, headers, body: payload })
  } catch {
    throw new ApiError(0, 'NETWORK', '网络连接失败，请检查网络后重试')
  }

  let json = null
  try {
    json = await res.json()
  } catch {
    // 非 JSON（如网关错误页）
  }

  if (res.status === 401) {
    onUnauthorized()
    throw new ApiError(401, json?.code || 'UNAUTHORIZED', json?.message || '登录已失效，请重新登录')
  }
  if (!res.ok) {
    throw new ApiError(res.status, json?.code || 'ERROR', json?.message || '请求失败（' + res.status + '）', json?.data)
  }
  return json ? json.data : null
}

export const http = {
  get: (path, query) => request('GET', path, { query }),
  post: (path, body, query) => request('POST', path, { body, query }),
  put: (path, body) => request('PUT', path, { body }),
  del: (path, query) => request('DELETE', path, { query }),
  upload: (path, form) => request('POST', path, { form }),
}

/** /api/files/{id} 需要带 token，不能直接放进 <img src>：取回 blob 生成本地地址 */
export async function fetchImageUrl(apiPath) {
  let res
  try {
    res = await fetch(apiPath, { headers: authHeaders() })
  } catch {
    throw new ApiError(0, 'NETWORK', '图片加载失败，请检查网络')
  }
  if (res.status === 401) {
    onUnauthorized()
    throw new ApiError(401, 'UNAUTHORIZED', '登录已失效，请重新登录')
  }
  if (!res.ok) throw new ApiError(res.status, 'FILE', res.status === 404 ? '原图已丢失' : '图片加载失败')
  return URL.createObjectURL(await res.blob())
}

/**
 * 下载导出文件（带 token，不能直接用 <a href>）：成功时按响应头里的文件名保存；
 * 后端返回 JSON 错误（如 EXPORT_TOO_LARGE）时抛 ApiError，data 里带后端给的数据。
 */
export async function download(path, query) {
  let res
  try {
    res = await fetch(buildUrl(path, query), { headers: authHeaders() })
  } catch {
    throw new ApiError(0, 'NETWORK', '网络连接失败，请检查网络后重试')
  }
  if (!res.ok) {
    const json = await res.json().catch(() => null)
    if (res.status === 401) onUnauthorized()
    throw new ApiError(res.status, json?.code || 'ERROR', json?.message || '导出失败（' + res.status + '）', json?.data)
  }
  const disposition = res.headers.get('Content-Disposition') || ''
  const m = /filename\*=UTF-8''([^;]+)/i.exec(disposition)
  const name = m ? decodeURIComponent(m[1]) : 'export.csv'
  const url = URL.createObjectURL(await res.blob())
  const a = document.createElement('a')
  a.href = url
  a.download = name
  document.body.appendChild(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
  return name
}
