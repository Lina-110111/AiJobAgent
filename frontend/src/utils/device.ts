/**
 * 设备/终端标识（多端同步用）。
 *
 * 一个浏览器标签页 = 一个 deviceSessionId（会话级，用于区分同机多标签页）；
 * 一台设备 = 一个 deviceId（localStorage 持久化，跨标签页、跨重启稳定）。
 *
 * 用途：
 * 1. 随请求头 X-Device-Id 上报，服务端把它写进同步事件，其它设备据此判断
 *    "这条事件是我自己发的回声" 并忽略，避免自己给自己再推一遍；
 * 2. 服务端在线状态按 deviceId 记录，可实现"同账号 N 端各自一份连接"；
 * 3. 同机多标签页用 BroadcastChannel 本地广播，不占服务端连接（见 tabcast.ts）。
 */

const DEVICE_KEY = 'job-agent-device-id'
const DEVICE_SESSION_KEY = 'job-agent-device-session'

function randomId(prefix: string): string {
  const cryptoObj = typeof crypto !== 'undefined' ? crypto : undefined
  const rand =
    cryptoObj && typeof cryptoObj.randomUUID === 'function'
      ? cryptoObj.randomUUID()
      : Math.random().toString(36).slice(2) + Date.now().toString(36)
  return `${prefix}-${rand}`
}

/** 读取（首次自动生成并持久化）本机设备标识 */
export function getDeviceId(): string {
  let id = ''
  try {
    id = localStorage.getItem(DEVICE_KEY) || ''
    if (!id) {
      id = randomId('dev')
      localStorage.setItem(DEVICE_KEY, id)
    }
  } catch {
    // 隐私模式等场景 localStorage 不可用：退化为会话内临时标识，功能仍可用
    id = randomId('dev-tmp')
  }
  return id
}

/** 本标签页会话标识：同一台设备开两个窗口时也能区分连接 */
export function getDeviceSessionId(): string {
  let id = ''
  try {
    id = sessionStorage.getItem(DEVICE_SESSION_KEY) || ''
    if (!id) {
      id = randomId('tab')
      sessionStorage.setItem(DEVICE_SESSION_KEY, id)
    }
  } catch {
    id = randomId('tab-tmp')
  }
  return id
}

/** 粗略终端类型，仅用于展示与埋点，不作为业务判断依据 */
export function deviceType(): 'desktop' | 'mobile' | 'tablet' {
  const ua = navigator.userAgent
  if (/Mobi|Android|iPhone|iPad|iPod/i.test(ua)) {
    return /iPad|Tablet/i.test(ua) ? 'tablet' : 'mobile'
  }
  return 'desktop'
}
