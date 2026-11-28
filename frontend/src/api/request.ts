import axios, { type AxiosInstance, type AxiosRequestConfig } from 'axios'
import { ElMessage } from 'element-plus'
import type { ApiResult } from '@/types/api'
import { getDeviceId, getDeviceSessionId } from '@/utils/device'

const TOKEN_KEY = 'job-agent-token'

declare module 'axios' {
  export interface AxiosRequestConfig {
    /** 静默请求：失败不弹全局提示，交给调用方处理（用于后台补拉、批量补发等） */
    silent?: boolean
  }
}

export function getToken(): string {
  return localStorage.getItem(TOKEN_KEY) || ''
}

export function setToken(token: string): void {
  localStorage.setItem(TOKEN_KEY, token)
}

export function clearToken(): void {
  localStorage.removeItem(TOKEN_KEY)
}

const instance: AxiosInstance = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  timeout: 120000
})

instance.interceptors.request.use((config) => {
  const token = getToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  // 多端同步：上报设备与会话标识，服务端据此做回声过滤与按设备在线态
  config.headers['X-Device-Id'] = getDeviceId()
  config.headers['X-Device-Session'] = getDeviceSessionId()
  return config
})

instance.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error?.response?.status
    const silent = Boolean(error?.config?.silent)
    if (status === 401) {
      clearToken()
      if (!silent) {
        ElMessage.error('登录状态已失效，请重新登录')
      }
      if (!location.hash.includes('/login')) {
        location.hash = '#/login'
      }
    } else if (status === 403) {
      if (!silent) {
        ElMessage.error('当前角色无权访问该功能')
      }
    } else if (!silent) {
      ElMessage.error(error?.response?.data?.message || '网络异常，请稍后重试')
    }
    return Promise.reject(error)
  }
)

/** 统一拆包：业务成功返回 data，业务失败抛出并提示（silent 请求只抛不提示）。 */
async function request<T>(config: AxiosRequestConfig): Promise<T> {
  const response = await instance.request<ApiResult<T>>(config)
  const body = response.data
  if (body.code !== 20000) {
    if (!config.silent) {
      ElMessage.error(body.message || '请求失败')
    }
    throw new Error(body.message)
  }
  return body.data
}

export const http = {
  get: <T>(url: string, params?: Record<string, unknown>, config?: AxiosRequestConfig) =>
    request<T>({ url, method: 'get', params, ...config }),
  post: <T>(url: string, data?: unknown, params?: Record<string, unknown>, config?: AxiosRequestConfig) =>
    request<T>({ url, method: 'post', data, params, ...config }),
  put: <T>(url: string, data?: unknown) => request<T>({ url, method: 'put', data }),
  delete: <T>(url: string) => request<T>({ url, method: 'delete' })
}

export default instance
