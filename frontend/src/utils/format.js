export const TYPE_LABEL = { CHOICE: '单选', MULTI: '多选', FILL: '填空', SUBJECTIVE: '主观' }
export const MASTERY_LABEL = ['未掌握', '复习中', '已掌握']
export const ROLE_LABEL = { STUDENT: '学生', TEACHER: '教师', PARENT: '家长', ADMIN: '管理员' }
const WEEK = ['日', '一', '二', '三', '四', '五', '六']

/** 角色中文名；未知角色原样返回，避免界面上出现空白 */
export function roleLabel(role) {
  return ROLE_LABEL[role] || role || ''
}

/** 后端时间为北京时间的 "2026-10-24T18:00:00"，按字面解析，不做时区换算 */
function parts(s) {
  const m = /^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2}))?/.exec(s || '')
  return m ? { y: +m[1], mo: +m[2], d: +m[3], h: m[4], mi: m[5] } : null
}

export function monthDay(s) {
  const p = parts(s)
  return p ? `${p.mo}月${p.d}日` : ''
}

export function monthDayTime(s) {
  const p = parts(s)
  return p ? `${p.mo}月${p.d}日 ${p.h ?? '00'}:${p.mi ?? '00'}` : ''
}

/** 北京时间的今天：{iso: '2026-10-17', label: '10月17日 星期五'}；设备时区不同也不会错位 */
export function today(date = new Date()) {
  const f = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit' })
  const iso = f.format(date)
  const [y, m, d] = iso.split('-').map(Number)
  return { iso, label: `${m}月${d}日 星期${WEEK[new Date(y, m - 1, d).getDay()]}` }
}

export function weekday(s) {
  const p = parts(s)
  if (!p) return ''
  return '周' + WEEK[new Date(p.y, p.mo - 1, p.d).getDay()]
}

export function isToday(s, today) {
  return (s || '').slice(0, 10) === today
}

/** 距离截止不足 24 小时 */
export function dueSoon(s, now = Date.now()) {
  const p = parts(s)
  if (!p) return false
  const due = Date.UTC(p.y, p.mo - 1, p.d, +(p.h ?? 0) - 8, +(p.mi ?? 0))
  return due - now < 24 * 3600 * 1000
}

export function mastery(v) {
  return v == null ? '—' : Number(v).toFixed(2)
}

/** 0~1 的小数转百分比（掌握度这类"越低越薄弱"的指标用百分比更直观） */
export function pct(v) {
  return v == null ? '—' : Math.round(Number(v) * 100) + '%'
}

/** 距离某个北京时间还剩几小时（向上取整，已过返回 0） */
export function hoursLeft(s, now = Date.now()) {
  const p = parts(s)
  if (!p) return 0
  const at = Date.UTC(p.y, p.mo - 1, p.d, +(p.h ?? 0) - 8, +(p.mi ?? 0))
  return Math.max(0, Math.ceil((at - now) / 3600000))
}

/** 北京时间的此刻，datetime-local 格式 "2026-10-17T18:05"；设备时区不同也不会错位 */
export function beijingNow(date = new Date()) {
  const f = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
  })
  const p = Object.fromEntries(f.formatToParts(date).map((x) => [x.type, x.value]))
  return `${p.year}-${p.month}-${p.day}T${p.hour}:${p.minute}`
}
