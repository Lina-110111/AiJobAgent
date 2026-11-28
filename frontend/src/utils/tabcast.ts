/**
 * 同机跨标签页广播（BroadcastChannel）。
 *
 * 为什么需要：同一浏览器开 3 个标签页时，如果每个页签都单独连 WebSocket，
 * 服务端要给同一台设备推 3 份，连接数与推送量都按页签数放大。这里让
 * "标签页之间"走本机广播，只有第一条连接真正订阅服务端推送，其余页签
 * 通过本机通道拿到同样的事件，服务端推送量按设备数而不是页签数计算。
 *
 * 注意：BroadcastChannel 只在同源、同一浏览器进程内有效，跨设备仍必须走
 * 服务端广播（见 Docs/A2-群发与多端同步选型方案.md）。不支持的环境自动降级为空实现。
 */

type Handler<T> = (payload: T) => void

export interface Tabcast<T> {
  post: (payload: T) => void
  close: () => void
}

export function createTabcast<T>(channelName: string, onMessage: Handler<T>): Tabcast<T> {
  const supported = typeof BroadcastChannel !== 'undefined'
  if (!supported) {
    return { post: () => undefined, close: () => undefined }
  }

  const channel = new BroadcastChannel(channelName)
  channel.onmessage = (event: MessageEvent) => {
    onMessage(event.data as T)
  }

  return {
    post: (payload: T) => {
      try {
        channel.postMessage(payload)
      } catch {
        // 页面正在卸载等场景下 postMessage 可能抛错，忽略即可
      }
    },
    close: () => {
      try {
        channel.close()
      } catch {
        // 已关闭则忽略
      }
    }
  }
}
