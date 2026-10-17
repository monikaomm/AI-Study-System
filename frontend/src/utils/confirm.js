import { ElMessageBox } from 'element-plus'

/**
 * 后端用 409 表示"需要用户确认"（如 CONFIRM_REQUIRED、EMPTY_LAYER_CONFIRM）。
 * 先按不确认调用；遇到指定 code 时用后端给的提示弹框，确认后带确认参数再调一次。
 * @param {(confirmed: boolean) => Promise} call
 * @returns 第二次（或第一次）调用的结果；用户取消时返回 undefined
 */
export async function withConfirm(call, codes = ['CONFIRM_REQUIRED'], options = {}) {
  try {
    return await call(false)
  } catch (e) {
    if (e.status !== 409 || !codes.includes(e.code)) throw e
    try {
      await ElMessageBox.confirm(e.message, options.title || '请确认', {
        confirmButtonText: options.confirmText || '确认',
        cancelButtonText: '取消',
        type: options.danger ? 'warning' : undefined,
      })
    } catch {
      return undefined
    }
    return call(true)
  }
}
