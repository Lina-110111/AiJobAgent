# 前端工程（AiJobAgent-Frontend）

Vue 3 + TypeScript + Vite + Element Plus + Pinia，端口 5173。

## 一、环境要求

- Node.js 18 以上（推荐 22）

## 二、首次启动

1. 复制 `.env.example` 为 `.env.development`，把 `VITE_API_TARGET` 填成后端地址（本机开发填本机后端 `http://localhost:8080`，后端在别的机器上填对应主机/IP）；
2. 在本目录（能看到 `package.json`）打开终端：

```bash
npm install
npm run dev
```

启动成功后浏览器打开：`http://localhost:5173`

> `npm install` 只在第一次拿到项目、或依赖版本变化时跑一次；日常开发直接 `npm run dev` 即可。

## 三、目录结构

源码目录：`src/`

| 目录/文件 | 作用 |
| --- | --- |
| `api/` | 接口封装：请求拦截、自动带 Token、401/403 处理 |
| `router/` | 路由表与登录守卫（按角色、权限码判断能否进页面） |
| `store/` | Pinia 全局状态：登录信息、权限码 |
| `layout/` | 整体布局、左侧菜单（按权限过滤） |
| `views/` | 页面：登录、岗位匹配、数据看板、个人档案、权限矩阵 |
| `components/` | 复用组件（图表封装） |
| `types/` | TypeScript 类型定义 |
| `public/` | 不改名的静态资源（图标等） |
| `vite.config.ts` | Vite 配置，已把 `/api` 代理到后端 8080 |

## 四、与后端对接

- 开发环境：前端跑在 5173，`/api`、`/files` 请求按 `.env.development` 里的 `VITE_API_TARGET` 转发到后端（本机开发默认指向本机后端 8080）；**后端需要先启动**。
- 后端不在本机 8080 时，不用改代码：改 `.env.development` 里的 `VITE_API_TARGET=http://后端主机:端口`，或参照 `.env.example` 配置。
- 环境变量：`.env.development`、`.env.production`，`VITE_API_BASE_URL=/api`。

## 五、演示账号（密码均为 123456）

| 角色 | 账号 |
| --- | --- |
| 学生 | `student01` |
| 辅导员 | `counselor01` |
| 企业 HR | `hr01` |
| 院系管理员 | `admin01` |
