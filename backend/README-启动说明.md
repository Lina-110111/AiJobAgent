# 后端工程（AiJobAgent-Backend）

Spring Boot 3.5 + MyBatis-Plus + MySQL 8，端口 8080。

## 一、环境要求（每台运行后端的电脑都要装好）

- JDK 17 以上（开发机用的是 JDK 21）
- Maven 3.9 以上
- MySQL 8.0
- Redis（本机 6379 端口，默认不设密码；验证码、短信/邮箱验证码、登录会话都存在这里。Windows 可用 tporadowski Redis 5.0.14 绿色版，解压后运行 `redis-server.exe` 即可，代码已兼容该版本）

> 装完 JDK 和 Maven 后，在终端分别执行 `java -version`、`mvn -v`，能打印版本号才算装好；提示"不是内部或外部命令"说明环境变量没配好。Redis 启动后用 `redis-cli ping` 能返回 `PONG` 才算就绪。

## 二、数据库初始化

脚本 `schema.sql` 里已包含 `CREATE DATABASE job_agent`，会自动建库，不用手动新建。

**方式一：图形化数据库工具（推荐答辩演示用）**

本机开发查看用免费的 **DBeaver Community**；答辩机器若装有已授权的 Navicat Premium 也可，两种工具的连接参数完全相同。

1. 新建 MySQL 连接：主机 `localhost`、端口 `3306`、数据库 `job_agent`、用户名 `root`，密码填本机 MySQL 的密码（和第三步本地配置里是同一个）；
   - DBeaver：菜单 `Database → New Database Connection`，驱动选 `Driver for MySQL 8 and later`；
   - Navicat：点「新建连接 → MySQL」；
2. 连上后依次运行 SQL 文件（DBeaver 菜单 `SQL Editor → Open SQL script`，或 Navicat「文件 → 运行 SQL 文件」）：先 `deploy/sql/schema.sql`（自动建库、建表），再 `deploy/sql/data.sql`（初始数据、演示账号、角色与权限）；
3. 刷新后展开 `job_agent` → `Tables`，打开 `sys_user`、`job_post` 等表；也可在 SQL 编辑器执行 `SELECT * FROM sys_user;`，结果集即可展示注册/岗位数据已经落库。

连接参数（两种工具通用）：

| 项 | 值 |
| --- | --- |
| 主机 | localhost |
| 端口 | 3306 |
| 数据库 | job_agent |
| 用户名 | root |
| 密码 | 本机 MySQL 密码（不写进代码） |

**方式二：命令行**

```bash
mysql -uroot -p < deploy/sql/schema.sql
mysql -uroot -p < deploy/sql/data.sql
```

数据库主机、端口、库名、账号在 `application.yml` 里有本机默认值（`localhost:3306/job_agent`、用户名 `root`），不用手动填；**只有数据库密码不写在代码里**，在第三步的本地配置文件中填写。换电脑/服务器时，用环境变量或本地配置覆盖地址即可，不用改代码。

## 三、首次本机配置（敏感信息不写进代码）

数据库密码、邮箱授权码、JWT 密钥都不写在 `application.yml` 里，由本机私有配置提供：

1. 复制 `src/main/resources/application-local.example.yml`，改名为 `application-local.yml`；
2. 在 `application-local.yml` 里填入你自己电脑的数据库密码、邮箱账号授权码（不用邮件功能可留空）、JWT 密钥；数据库地址默认本机，不用改；
3. `application-local.yml` 是本机私有文件，**不要打进交付包，也不要提交到代码仓库**。

> 换电脑/换服务器时，也可以不建本地文件，直接用环境变量覆盖：`DB_HOST`、`DB_PORT`、`DB_NAME`、`DB_USERNAME`、`DB_PASSWORD`、`MAIL_USERNAME`、`MAIL_PASSWORD`、`JWT_SECRET`。

## 四、启动方式

在本目录（能看到 `pom.xml`）打开终端，执行：

```bash
mvn -s settings.xml spring-boot:run
```

- `-s settings.xml` 表示使用项目自带的阿里云镜像配置，下载依赖更快；如果自己的 Maven 已配好镜像，也可以直接 `mvn spring-boot:run`。
- 第一次启动会下载依赖，耗时较长，属正常现象。

**看到下面这行日志就算启动成功：**

```
Started JobAgentApplication in xx.xxx seconds
Tomcat started on port 8080
```

启动成功后：

- 后端地址：`http://localhost:8080`
- 接口文档：`http://localhost:8080/swagger-ui.html`

**常见问题：**

- 报数据库连接失败：先确认 MySQL 已启动、`job_agent` 库已导入 SQL，再检查 `application-local.yml` 里的库名/账号/密码。
- 连不上 Redis：确认本机 Redis 已启动、6379 端口在监听；用 `redis-cli ping` 应返回 `PONG`；再检查 `REDIS_HOST`/`REDIS_PORT`/`REDIS_PASSWORD` 配置。
- 下载依赖超时：确认用了 `-s settings.xml`（阿里云镜像），或检查网络。
- 端口 8080 被占用：关掉占用 8080 的程序，或改 `application.yml` 里的 `server.port`。

## 五、Redis 存储说明

Redis 用来替代原先的 JVM 内存存储，所有键带 `job-agent:` 前缀，均设置 TTL 到期自动清除：

| 用途 | 键规则 | 有效期 | 一次性消费 |
| --- | --- | --- | --- |
| 图形数字验证码 | `job-agent:captcha:img:<captchaId>` | 2 分钟 | 是，校验取出即删 |
| 顺序点选验证码 | `job-agent:captcha:click:<captchaId>` | 2 分钟 | 是 |
| 短信验证码 | `job-agent:sms:code:<手机号>` | 5 分钟 | 是 |
| 邮箱验证码 | `job-agent:email:code:<邮箱>` | 5 分钟 | 是 |
| 登录会话 | `job-agent:session:<token>` | 同 JWT 有效期 | 登出时删除 |

答辩演示可直接看这几个接口：

- `GET /api/captcha/session`：查看 Redis 中尚未过期的验证码记录；
- `GET /api/auth/sessions`：查看 Redis 中的在线登录会话；
- `POST /api/auth/logout`：删除当前令牌对应的服务端会话。

Redis 地址、端口、密码走环境变量或本地配置：`REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`，默认本机 `localhost:6379`，换机器时覆盖即可，不用改代码。

## 六、目录结构

源码根目录：`src/main/java/`

| 包 | 作用 |
| --- | --- |
| `config` | 安全配置、MyBatis-Plus 分页、大模型配置 |
| `security` | JWT 令牌、认证过滤器、登录用户主体、Redis 登录会话 |
| `common` | 统一响应 Result、异常、工具类、常量 |
| `agent` | 智能体调度、提示词、大模型客户端、本地规则引擎 |
| `modules` | 业务模块（见下表） |

`modules` 下的业务模块：

| 模块 | 作用 |
| --- | --- |
| `auth` | 注册、登录、验证码、手机/邮箱登录、找回密码 |
| `user` | 用户档案、角色、权限、RBAC 矩阵 |
| `job` | 岗位发布、检索、匹配、投递 |
| `resume` | 简历 |
| `internship` | 实习申请、实习日志 |
| `interview` | 面试训练 |
| `policy` | 政策问答 |
| `dashboard` | 就业数据看板统计 |

每个模块内固定五层：`controller`（接口）→ `service`（业务）→ `mapper`（数据库查询）→ `entity`（表实体）→ `dto`（入参/出参）。

## 七、与前端对接

前端通过 `/api` 代理访问本工程 8080 端口；跨域已在安全配置中放开。后端接口统一返回 `{ code, message, data }` 结构。
