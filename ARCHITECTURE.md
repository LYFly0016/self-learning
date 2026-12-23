# Cloudfly 项目架构说明（site + houseprice）

> 文档版本：1.2  
> 更新日期：2026-12-08  
> 适用代码：`houseprice` 与 `site` 当前 `main` 分支  
> 说明：本文档从代码、配置与部署文件出发，描述项目当前的真实架构；未实现的规划内容会明确标注。
> 部署、证书和 CI/CD 的操作入口以各 `README`、`houseprice/DEPLOY.md` 和 `deploy/README.md` 为准，本文不重复操作步骤。

> **2026-12-08 架构变更**：个人学习站已从 `houseprice` 拆分为独立项目
> [`site/`](site/README.md)（Spring Boot + Thymeleaf + CommonMark，
> 默认端口 8090，不依赖 MySQL/Redis）。`houseprice` 现在只负责房价 Demo。
> 统一 Nginx 入口为 [`deploy/nginx/cloudfly.conf`](deploy/nginx/cloudfly.conf)：
> `/api/`、`/cloud/house-price/`、Swagger → Demo，`/`、`/notes/**` 与站点静态资源 → 学习站。

---

## 目录

1. [项目概述](#1-项目概述)
2. [总体架构](#2-总体架构)
3. [代码目录结构](#3-代码目录结构)
4. [分模块详解](#4-分模块详解)
5. [关键请求链路](#5-关键请求链路)
6. [数据模型与存储设计](#6-数据模型与存储设计)
7. [安全设计](#7-安全设计)
8. [可靠性与性能设计](#8-可靠性与性能设计)
9. [配置说明](#9-配置说明)
10. [运维手册索引](#10-运维手册索引)
11. [已知限制与改进建议](#11-已知限制与改进建议)
12. [附录](#12-附录)

---

## 1. 项目概述

### 1.1 项目定位

本仓库包含两个可独立部署的 Spring Boot 应用：

| 应用 | 定位 | 说明 |
| --- | --- | --- |
| `site/` | 个人学习站 | 「Cloudfly学习总结」：首页、四个学习板块、Markdown 笔记文章页；不依赖数据库/Redis |
| `houseprice/` | 房价数据 Demo 与云端运维实践 | 静态页面 + REST API：本地演示数据、国家统计局 70 城房价指数；Docker 三实例、Redis 会话、监控、CI/CD、备份、压测 |

两个应用不是微服务拆分，而是按“内容站 / 有状态 Demo”的职责与发布节奏拆分：

- 学习站只读 Markdown，启动快、故障面小，发笔记不需要重建 Demo 镜像；
- 房价 Demo 保留 MySQL、Redis、登录限流和多实例负载均衡；
- Nginx 作为统一入口，按路径把请求分发到两个上游，对外仍是一个站点体验。

### 1.2 核心能力

- 用户注册、登录、登出、当前用户查询。
- 基于 Redis 的服务端会话，支持多实例共享。
- 基于 Redis 的注册/登录限流与登录失败计数。
- 本地 MySQL 演示房价数据查询。
- 国家统计局 70 城住宅销售价格指数查询，带内存缓存与上游故障降级。
- 个人学习站：独立 `site/` 应用，Thymeleaf + Markdown 自动加载渲染，无数据库/Redis 依赖。
- 页脚展示 ICP 备案号 `粤ICP备2026200568号` 与按域名区分的公安联网备案号（学习站与 Demo 页面）。
- 统一错误码与统一 JSON 错误响应（Demo）。
- Demo Docker 三实例 + 学习站单实例，统一 Nginx 入口与 `least_conn` 负载均衡。
- 两个应用的 Actuator 健康检查、Prometheus 指标（Demo）、轻量告警脚本。
- GitHub Actions 分别构建、推送 ACR、SSH 发布两个应用。
- Redis RDB 备份、压测脚本、部署与分布式文档。

### 1.3 技术栈

| 分类 | 技术 | 版本/说明 | 所属 |
| --- | --- | --- | --- |
| 语言 | Java | 17 | 两者 |
| 框架 | Spring Boot | 4.1.1 | 两者 |
| Web | Spring MVC | `spring-boot-starter-webmvc` | 两者 |
| 持久层 | Spring Data JPA / Hibernate | `spring-boot-starter-data-jpa` | houseprice |
| 数据库 | MySQL | 阿里云 RDS，驱动 `mysql-connector-j` | houseprice |
| 缓存/会话 | Redis | Spring Data Redis（Lettuce），`StringRedisTemplate` | houseprice |
| 模板 | Thymeleaf | `spring-boot-starter-thymeleaf` | site |
| Markdown | CommonMark + GFM Tables | 0.24.0 | site |
| API 文档 | springdoc-openapi | 3.2.0 | houseprice |
| 认证加密 | BCrypt | `spring-security-crypto`（无 Spring Security 过滤链） | houseprice |
| 校验 | Bean Validation | `spring-boot-starter-validation` | houseprice |
| 监控 | Actuator + Micrometer | Prometheus Registry（Demo），site 仅 health/info | 两者 |
| 构建 | Maven Wrapper | Maven 3.9（Docker 构建阶段） | 两者 |
| 容器 | Docker / Docker Compose | Demo 三实例 + Redis；site 单实例 | 两者 |
| 反向代理 | Nginx | TLS 终止、路径分流、Demo 负载均衡、安全头 | 共用 |
| CI/CD | GitHub Actions | 两个 workflow 分别构建 → ACR → ECS | 两者 |

`site/` 只依赖 Web MVC、Thymeleaf、CommonMark、Actuator；JPA、MySQL、Redis、
springdoc、BCrypt 只属于 `houseprice/`。

---

## 2. 总体架构

### 2.1 运行时拓扑

```text
                             公网
                               │
                     HTTPS 443 │ HTTP 80（301 跳转）
                               ▼
                 ┌──────────────────────────────┐
                 │            Nginx             │
                 │  TLS 终止 / 安全头 / 日志     │
                 │  upstream least_conn         │
                 └──────┬───────┬───────┬───────┘
                        │       │       │
             127.0.0.1:8080  :8081   :8082
                        │       │       │
                 ┌──────▼───────▼───────▼──────┐
                 │      Spring Boot 应用        │
                 │  app1 / app2 / app3（同镜像） │
                 │                              │
                 │  site  auth  price  realdata │
                 └──────┬───────────────┬───────┘
                        │               │
                  Redis:6379       MySQL（RDS）
              Session / 限流计数   users / house_prices
                        │
                        └──▶ 国家统计局 data.stats.gov.cn（出站）
```

> 拆分后（2026-12-08）：上图中的 `site` 模块已独立为 `site/` 应用，监听
> `127.0.0.1:8090`。Nginx 按路径分流：`/`、`/notes/**`、`/css/site.css`、
> `/js/site.js` 等 → site；`/api/`、`/cloud/house-price/`、`/swagger-ui/`、
> `/v3/api-docs` → houseprice。两个应用共享同一个 Nginx 入口和证书。

**管理面（不经过 Nginx，不发布到宿主机）：**

```text
app1/app2/app3:8081/actuator/health|metrics|prometheus
        ▲
        │ docker inspect / docker exec
health-alert.sh（systemd timer 每分钟执行）
        │
        └──▶ 钉钉/自定义 webhook（仅状态变化时）

GitHub Actions ──▶ 阿里云 ACR ──SSH──▶ ECS ──▶ docker compose 滚动重建
```

### 2.2 分层结构

**houseprice（房价 Demo，有状态）**

```text
表现层
├── 静态页面              static/cloud/house-price/*.html
└── REST Controller       AuthController、HousePriceController、RealHousePriceController、DemoHomeController

应用层
├── UserService           用户注册、登录、更新
├── HousePriceService     本地演示数据查询
├── NbsHousePriceService  真实指数缓存、组装、降级
└── RedisService          Session、限流计数

领域/持久层
├── User / UserRepository
└── HousePrice / HousePriceRepository

基础设施
├── common                错误码、业务异常、统一响应、全局异常处理、实例头
├── config                Web 拦截器、OpenAPI
└── interceptor           Session 认证
```

**site（学习站，无状态）**

```text
表现层
├── HomeController        首页
├── NoteController        板块页、文章页
└── Thymeleaf 模板        templates/**

应用层
└── NoteService           Markdown 加载、解析、渲染

资源
└── classpath:notes/{android,ai,cloud,others}/*.md
```

调用方向：

```text
houseprice: Controller → Service → Repository → MySQL
houseprice: Controller → RedisService → Redis
houseprice: RealHousePriceController → NbsHousePriceService → NbsHousePriceClient → 统计局
site:       Controller → NoteService → classpath Markdown
houseprice: 所有 Web 异常 ──▶ GlobalExceptionHandler
```

### 2.3 模块总览

| 编号 | 模块 | 主要职责 | 关键入口 |
| --- | --- | --- | --- |
| 4.1 | 启动与配置 | 启动应用、Web 拦截器注册、OpenAPI、全局配置 | `HousepriceApplication` |
| 4.2 | 公共基础 | 错误码、异常、统一响应、实例标识 | `GlobalExceptionHandler` |
| 4.3 | 用户认证 | 注册、登录、会话、限流、用户管理 | `AuthController` |
| 4.4 | 测试房价 | 本地 MySQL 演示数据查询 | `HousePriceController` |
| 4.5 | 真实房价 | 国家统计局 70 城指数、缓存、降级 | `RealHousePriceController` |
| 4.6 | 个人学习站（独立 `site/`） | 首页、笔记板块、文章渲染 | `site/` |
| 4.7 | 前端静态页面 | 学习站模板资源 + Demo 静态页面与原生 JS | `site/` / `static/cloud/house-price/` |
| 4.8 | 数据访问与存储 | MySQL 表映射、Redis Key、原子计数（仅 Demo） | Repository / `RedisService` |
| 4.9 | 部署与运行 | 两个部署单元、统一 Nginx、HTTPS、环境变量 | 各自 `Dockerfile` / `compose` + `deploy/nginx/cloudfly.conf` |
| 4.10 | 监控与可观测性 | Actuator、实例头、健康告警 | `houseprice/deploy/monitoring/` |
| 4.11 | 备份与恢复 | Redis RDB 备份、恢复、RDS 备份说明 | `houseprice/scripts/redis_backup.sh` |
| 4.12 | 压测 | 并发请求、延迟分位、实例分布 | `houseprice/scripts/load_test.py` |
| 4.13 | CI/CD | 构建、推镜像、ECS 滚动发布 | `.github/workflows/deploy.yml` |
| 4.14 | 文档与测试 | 部署/分布式/CI 文档、冒烟测试 | `*.md`、`houseprice/src/test/` |

---

## 3. 代码目录结构

```text
linux-server-learning/
├── .github/workflows/
│   ├── deploy.yml                   # 房价 Demo：构建/推送/滚动重建三实例
│   └── deploy-site.yml              # 学习站：构建/推送/重建 site 容器
├── deploy/
│   ├── README.md                    # 域名、证书、分流与安装说明
│   ├── nginx/cloudfly.conf          # 统一入口：/ -> site，/api & /cloud/house-price -> demo
│   ├── nginx/snippets/              # 公共 server 设置与 location 分流
│   └── setup-nginx-https.sh         # 证书检查 + 统一入口安装
├── site/                            # 学习站（独立应用）
│   ├── pom.xml
│   ├── mvnw / mvnw.cmd / .mvn/
│   ├── Dockerfile
│   ├── docker-compose.yml
│   ├── README.md
│   └── src/
│       ├── main/java/com/cloud/site/
│       │   ├── SiteApplication.java
│       │   ├── HomeController.java
│       │   ├── NoteController.java
│       │   ├── NoteService.java
│       │   ├── Note.java
│       │   ├── SiteSection.java
│       │   ├── SiteSections.java
│       │   ├── SiteProfile.java
│       │   └── SiteModelAdvice.java
│       ├── main/resources/
│       │   ├── application.properties
│       │   ├── notes/{android,ai,cloud,others}/*.md
│       │   ├── static/{css/site.css,js/site.js,favicon.svg,robots.txt}
│       │   └── templates/{index.html,fragments,notes}
│       └── test/java/com/cloud/site/
│           └── SiteApplicationTests.java
│
├── houseprice/                      # 房价 Demo（独立应用）
│   ├── README.md                    # 项目入口
│   ├── DEPLOY.md / DISTRIBUTED.md / CI_CD.md
│   ├── pom.xml
│   ├── mvnw / mvnw.cmd / .mvn/
│   ├── Dockerfile
│   ├── docker-compose.yml           # app / app2 / app3 + Redis
│   ├── .env.example
│   ├── deploy/                      # 备份、监控
│   ├── scripts/                     # 压测、Redis 备份
│   └── src/
│       ├── main/java/com/cloud/houseprice/
│       │   ├── HousepriceApplication.java
│       │   ├── common/
│       │   ├── config/              # Web 拦截器、OpenAPI
│       │   ├── controller/          # Auth/HousePrice/DemoHome/RealHousePrice
│       │   ├── dto/
│       │   ├── entity/
│       │   ├── interceptor/
│       │   ├── realdata/
│       │   ├── repository/
│       │   └── service/
│       ├── main/resources/
│       │   ├── application.properties        # 本地配置，不提交
│       │   ├── application-example.properties
│       │   └── static/cloud/house-price/
│       │       ├── *.html
│       │       ├── app.css
│       │       └── {auth,house-price,real-house-price}.js
│       └── test/java/com/cloud/houseprice/
│           └── HousepriceApplicationTests.java
├── ARCHITECTURE.md                  # 总体架构（site + houseprice）
└── README.md
```

---

## 4. 分模块详解

### 4.1 启动与配置模块

#### 职责

- 启动 Spring Boot 应用。
- 注册 Session 认证拦截器。
- 提供 OpenAPI/Swagger 文档定义。
- 集中管理应用、数据库、Redis、Actuator、NBS 等配置。

#### 关键文件

| 文件 | 作用 |
| --- | --- |
| [HousepriceApplication.java](houseprice/src/main/java/com/cloud/houseprice/HousepriceApplication.java) | `@SpringBootApplication` 启动类 |
| [OpenApiConfig.java](houseprice/src/main/java/com/cloud/houseprice/config/OpenApiConfig.java) | OpenAPI 元信息与 Cookie 安全方案 |
| [WebConfig.java](houseprice/src/main/java/com/cloud/houseprice/config/WebConfig.java) | 注册 `SessionAuthInterceptor` |
| `application.properties` | 本地主配置（不提交） |
| [application-example.properties](houseprice/src/main/resources/application-example.properties) | 脱敏本地配置模板 |

#### 启动类

`HousepriceApplication` 只有标准入口：

```java
@SpringBootApplication
public class HousepriceApplication {
    public static void main(String[] args) {
        SpringApplication.run(HousepriceApplication.class, args);
    }
}
```

默认组件扫描范围是 `com.cloud.houseprice` 及其子包，`config` 目录与声明包一致。

#### Web 配置

```java
registry.addInterceptor(sessionAuthInterceptor)
        .addPathPatterns(
                "/api/house-prices",
                "/api/house-prices/**"
        );
```

效果：

| 路径 | 是否经过 Session 拦截器 | 说明 |
| --- | --- | --- |
| `/api/house-prices` | 是 | 本地测试房价接口 |
| `/api/house-prices/real` | 是 | 真实房价指数接口（匹配 `/**`） |
| `/api/auth/**` | 否 | 登录、注册、me、登出自行处理认证 |
| `/`、`/index.html` | 否 | 跳转到 `/cloud/house-price/index.html` |
| `/cloud/house-price/**` | 否 | Demo 静态页面与资源 |
| `/actuator/**` | 否 | 位于独立管理端口 8081 |

#### OpenAPI 配置

- 文档标题：`Cloudfly Cloud Lab API`，版本 `1.0.0`。
- 注册安全方案 `SessionCookie`：
  - 类型：API Key
  - 位置：Cookie
  - 参数名：`SESSION_ID`
- Swagger UI 与 OpenAPI JSON 由 springdoc 默认路径提供，项目未额外定制路径。
- Controller 上的 `@SecurityRequirement(name = "SessionCookie")` 仅为文档标注，不参与实际鉴权。

#### 主配置分组

| 分组 | 关键配置 | 说明 |
| --- | --- | --- |
| 服务 | `server.port`、`server.address` | 默认 8080 / 127.0.0.1，容器内必须 0.0.0.0 |
| 代理 | `server.forward-headers-strategy` | 默认 `none`；可信 Nginx 前置时改 `native` |
| 数据库 | `spring.datasource.*` | RDS 连接串、账号、密码、Hikari 池大小 |
| Redis | `spring.data.redis.*` | 主机、端口、密码、TLS、超时 |
| JPA | `ddl-auto=none`、`open-in-view=false` | 表结构不由应用自动创建 |
| 管理 | `management.server.port` | 8081，仅容器内网 |
| 实例 | `site.instance-id` | 响应头 `X-Instance` 的值 |
| NBS | `houseprice.nbs.*` | 统计局接口地址、数据集/指标 ID、缓存与超时 |

#### 注意事项

- `application.properties` 已被 `.gitignore` 忽略；新环境先复制
  `application-example.properties` 并填写数据库、Redis 连接信息。
- 生产环境优先通过环境变量覆盖，配置项与 `.env.example` 对应。

---

### 4.2 公共基础模块（common）

#### 职责

为所有模块提供统一的错误码、异常类型、错误响应结构和全局异常处理，并提供实例标识响应头。

#### 关键文件

| 文件 | 作用 |
| --- | --- |
| [ErrorCode.java](houseprice/src/main/java/com/cloud/houseprice/common/ErrorCode.java) | 错误码枚举，绑定 HTTP 状态与默认信息 |
| [BusinessException.java](houseprice/src/main/java/com/cloud/houseprice/common/BusinessException.java) | 携带错误码的业务异常 |
| [ApiErrorResponse.java](houseprice/src/main/java/com/cloud/houseprice/common/ApiErrorResponse.java) | 统一错误响应体 |
| [GlobalExceptionHandler.java](houseprice/src/main/java/com/cloud/houseprice/common/GlobalExceptionHandler.java) | `@RestControllerAdvice` 全局异常转换 |
| [InstanceIdFilter.java](houseprice/src/main/java/com/cloud/houseprice/common/InstanceIdFilter.java) | 给响应加 `X-Instance` 头 |

#### 错误码

| 错误码 | HTTP 状态 | 默认信息 |
| --- | --- | --- |
| `VALIDATION_ERROR` | 400 | 参数校验失败 |
| `BAD_REQUEST` | 400 | 请求参数错误 |
| `UNAUTHORIZED` | 401 | 未登录或会话已失效 |
| `FORBIDDEN` | 403 | 没有权限执行该操作 |
| `NOT_FOUND` | 404 | 请求的资源不存在 |
| `METHOD_NOT_ALLOWED` | 405 | 请求方法不支持 |
| `CONFLICT` | 409 | 资源冲突 |
| `UNSUPPORTED_MEDIA_TYPE` | 415 | 不支持的媒体类型 |
| `TOO_MANY_REQUESTS` | 429 | 请求过于频繁 |
| `UPSTREAM_ERROR` | 502 | 上游数据服务暂时不可用 |
| `INTERNAL_ERROR` | 500 | 服务器内部错误 |

`ErrorCode.fromStatus(...)` 可把 `ResponseStatusException` 等标准异常的状态码映射回本项目的错误码体系。

#### 统一错误响应

```json
{
  "code": "VALIDATION_ERROR",
  "message": "username: 用户名不能为空",
  "timestamp": "2026-12-07T16:05:00.123+08:00"
}
```

#### 全局异常处理覆盖范围

| 异常 | 处理结果 |
| --- | --- |
| `MethodArgumentNotValidException` | 400，拼接字段级校验消息 |
| `HandlerMethodValidationException` | 400，方法参数校验消息 |
| `ConstraintViolationException` | 400，约束路径 + 消息 |
| `MissingServletRequestParameterException` | 400，提示缺少参数名 |
| `MissingRequestCookieException` | 400，提示缺少 Cookie 名 |
| `MethodArgumentTypeMismatchException` | 400，提示参数类型错误 |
| `HttpMessageNotReadableException` | 400，请求体缺失或 JSON 错误 |
| `HttpMediaTypeNotSupportedException` | 415 |
| `HttpRequestMethodNotSupportedException` | 405 |
| `NoResourceFoundException` | 404 |
| `BusinessException` | 按错误码返回 |
| `ResponseStatusException` | 按状态码映射错误码 |
| 其他 `Exception` | 500，记录完整日志，客户端只看到通用信息 |

所有响应显式设置 `Content-Type: application/json`，避免内容协商失败后退回 Whitelabel 错误页。

#### 实例标识过滤器

```java
response.setHeader("X-Instance", instanceId);
```

- 实例名来自 `site.instance-id`，默认 `app1`。
- Compose 中分别注入 `app1`、`app2`、`app3`。
- 用于验证 Nginx 分发是否均匀、排查请求落到哪个实例。

---

### 4.3 用户认证与用户管理模块

#### 职责

- 用户注册、登录、登出、当前用户查询。
- 密码 BCrypt 存储与校验。
- 基于 Redis 的 Session 管理。
- IP 级注册/登录限流与失败计数。
- 受保护接口的会话拦截。

#### 关键文件

| 文件 | 作用 |
| --- | --- |
| [AuthController.java](houseprice/src/main/java/com/cloud/houseprice/controller/AuthController.java) | 认证接口、限流、Cookie 处理 |
| [UserService.java](houseprice/src/main/java/com/cloud/houseprice/service/UserService.java) | 用户创建、登录校验、查询、更新、删除 |
| [RedisService.java](houseprice/src/main/java/com/cloud/houseprice/service/RedisService.java) | Session 与限流计数封装 |
| [SessionAuthInterceptor.java](houseprice/src/main/java/com/cloud/houseprice/interceptor/SessionAuthInterceptor.java) | 受保护接口的会话校验 |
| [User.java](houseprice/src/main/java/com/cloud/houseprice/entity/User.java) | `users` 表实体 |
| [UserRepository.java](houseprice/src/main/java/com/cloud/houseprice/repository/UserRepository.java) | 用户持久化 |
| [LoginRequest.java](houseprice/src/main/java/com/cloud/houseprice/dto/LoginRequest.java) | 登录请求体 |
| [RegisterRequest.java](houseprice/src/main/java/com/cloud/houseprice/dto/RegisterRequest.java) | 注册请求体（带校验注解） |
| [UserResponse.java](houseprice/src/main/java/com/cloud/houseprice/dto/UserResponse.java) | 对外用户信息（不含密码） |

#### 接口一览

| 方法 | 路径 | 认证 | 限流 | 说明 |
| --- | --- | --- | --- | --- |
| POST | `/api/auth/register` | 否 | 5 次/小时/IP | 注册后直接返回用户信息 |
| POST | `/api/auth/login` | 否 | 请求 30 次/15 分钟/IP；失败 10 次/15 分钟/IP | 成功设置 Session Cookie |
| GET | `/api/auth/me` | 是 | 无 | 通过 Redis Session 读取当前用户 |
| POST | `/api/auth/logout` | 否 | 无 | 删除 Session 并清除 Cookie |

#### 注册流程

```text
POST /api/auth/register
  → @Valid 校验 RegisterRequest
  → 客户端 IP 做 SHA-256 → rate:register:ip:{hash}
  → incrementWithExpiry，超过 5 次 → 429 TOO_MANY_REQUESTS
  → 用户名 trim + 转小写
  → 昵称 trim，空串转 null
  → 校验密码 UTF-8 字节数 ≤ 72（BCrypt 上限）
  → UserService.create
      - 用户名格式 [a-z0-9_]{3,50}
      - 密码 8–72 字节
      - 查询用户名是否已存在 → 409 CONFLICT
      - BCrypt 编码密码
      - saveAndFlush；并发唯一键冲突也转 409
  → 返回 UserResponse（id / username / nickname）
```

#### 登录流程

```text
POST /api/auth/login
  → 客户端 IP 做 SHA-256
  → rate:login:request:ip:{hash} 计数，超过 30/15min → 429
  → 用户名格式校验
  → 密码非空且 ≤ 72 字节
  → 查询 rate:login:failure:ip:{hash}，达到 10 次 → 429
  → UserService.login
      - 按小写用户名查询
      - 用户不存在或 BCrypt 不匹配 → null
  → 失败：失败计数 +1，返回 401 UNAUTHORIZED
  → 成功：删除失败计数
  → 32 字节 SecureRandom → Base64URL Session ID
  → Redis: session:{sessionId} = userId，TTL 1800 秒
  → Set-Cookie: SESSION_ID=...; Path=/; HttpOnly; SameSite=Lax;
                Max-Age=1800; [Secure]
  → Cache-Control: no-store
  → 返回 UserResponse
```

Cookie 的 `Secure` 属性只在 `request.isSecure()` 为真时追加。前置 Nginx 终止 HTTPS 时，需要：

- `server.forward-headers-strategy=native`；
- Nginx 传递 `X-Forwarded-Proto $scheme`。

否则应用会认为请求是 HTTP，Cookie 不带 `Secure`。

#### 当前用户与登出

- `/api/auth/me`：
  1. 从 Cookie 读取 `SESSION_ID`，缺失或空白 → 401。
  2. Redis 查询 `session:{id}`，不存在 → 401。
  3. 解析 userId，非法则删除会话并返回 401。
  4. 查询用户，不存在则删除会话并返回 401。
  5. 返回 `UserResponse`。
- `/api/auth/logout`：
  1. 若 Cookie 存在则删除 Redis Session。
  2. 返回 `Max-Age=0` 的同名 Cookie。
  3. 响应体为纯文本 `logout success`。

#### 用户服务

`UserService` 提供：

| 方法 | 用途 | 当前调用方 |
| --- | --- | --- |
| `create(User)` | 注册，参数校验 + BCrypt + 唯一性检查 | `AuthController.register` |
| `login(username, password)` | 查询用户并校验密码 | `AuthController.login` |
| `findById(Long)` | 按 ID 查询 | `AuthController.me` |
| `findAll()` | 查询全部用户 | 暂无 HTTP 调用 |
| `update(Long, User)` | 更新用户名/昵称/密码 | 暂无 HTTP 调用 |
| `delete(Long)` | 删除用户 | 暂无 HTTP 调用 |

`findAll` / `update` / `delete` 是预留的管理能力，目前没有对应 Controller。

#### Redis Session 与限流封装

`RedisService` 提供：

| 方法 | 说明 |
| --- | --- |
| `set(key, value, seconds)` | 写入带 TTL 的字符串 |
| `get(key)` | 读取字符串 |
| `delete(key)` | 删除 Key |
| `incrementWithExpiry(key, seconds)` | Lua 原子 `INCR` + 首次 `EXPIRE` |
| `getCounter(key)` | 读取计数，非法值抛异常 |
| `setSession(sessionId, userId, seconds)` | 写 `session:{id}` |
| `getSession(sessionId)` | 读 `session:{id}` |
| `deleteSession(sessionId)` | 删除 `session:{id}` |

原子计数脚本：

```lua
local count = redis.call('INCR', KEYS[1]);
if count == 1 then
  redis.call('EXPIRE', KEYS[1], ARGV[1]);
end;
return count;
```

设计意图：只在首次计数时设置过期时间，后续计数不延长窗口，避免持续请求导致限流窗口被无限刷新。

#### Session 拦截器

```text
preHandle(request, response, handler)
  1. 遍历 Cookie，查找 SESSION_ID
  2. 缺失 / 空白 / 长度 > 128 → ResponseStatusException(401)
  3. 查询 Redis session:{id}
  4. 不存在或空白 → ResponseStatusException(401)
  5. 返回 true，继续执行 Controller
```

拦截器抛出的 `ResponseStatusException` 由 `GlobalExceptionHandler` 统一转为 `ApiErrorResponse`。

#### 用户实体

表名：`users`

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `id` | Long | 主键，自增 | 用户 ID |
| `username` | String | 非空、唯一、长度 50 | 登录名，统一小写 |
| `password_hash` | String | 非空、长度 255 | BCrypt 哈希 |
| `nickname` | String | 长度 50，可空 | 昵称 |
| `created_at` | LocalDateTime | 非空 | 创建时间 |
| `updated_at` | LocalDateTime | 非空 | 更新时间 |

`@PrePersist` 同时设置创建/更新时间；`@PreUpdate` 刷新更新时间。

#### 安全设计要点

- 仅引入 `spring-security-crypto`，没有 Spring Security 过滤链、CSRF Token、方法级权限。
- 会话 Cookie 使用 `HttpOnly` + `SameSite=Lax`，降低 XSS 窃取与跨站请求风险。
- 登录失败信息统一为 `username or password incorrect`，不区分用户是否存在。
- 限流 Key 使用客户端 IP 的 SHA-256，不把原始 IP 写入 Redis Key。
- 并发注册由数据库唯一索引兜底，避免“先查后插”的竞态。
- 前端 `login.html` 的密码 `minlength=6` 与注册页的 8 位不一致，后端登录只要求非空，见 11.4。

---

### 4.4 测试房价数据模块

#### 职责

提供本地 MySQL 中的演示房价数据查询，用于测试、对比和保留旧版 Demo 功能。

#### 关键文件

| 文件 | 作用 |
| --- | --- |
| [HousePriceController.java](houseprice/src/main/java/com/cloud/houseprice/controller/HousePriceController.java) | `GET /api/house-prices` |
| [HousePriceService.java](houseprice/src/main/java/com/cloud/houseprice/service/HousePriceService.java) | 默认区县与查询分支 |
| [HousePrice.java](houseprice/src/main/java/com/cloud/houseprice/entity/HousePrice.java) | `house_prices` 表实体 |
| [HousePriceRepository.java](houseprice/src/main/java/com/cloud/houseprice/repository/HousePriceRepository.java) | JPA 查询方法 |

#### 接口

```http
GET /api/house-prices?district=巴南区&community=某某小区
```

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `district` | 否 | 行政区；为空时默认「巴南区」 |
| `community` | 否 | 小区名称，包含匹配 |

#### 查询逻辑

```text
district 为空/空白 → 使用 "巴南区"
community 为空/空白 → findByDistrict(district)
否则               → findByDistrictAndCommunityContaining(district, community)
```

#### 实体字段

表名：`house_prices`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | Long | 主键，自增 |
| `city` | String | 城市，非空 |
| `district` | String | 区县，非空 |
| `community` | String | 小区，非空 |
| `area` | BigDecimal(10,2) | 面积，非空 |
| `roomCount` | Integer | 户型/房间数 |
| `totalPrice` | BigDecimal(12,2) | 总价，非空 |
| `unitPrice` | BigDecimal(12,2) | 单价，非空 |
| `tradeDate` | LocalDate | 成交日期 |
| `createdAt` | LocalDateTime | 记录创建时间 |

#### 设计说明

- 接口受 `SessionAuthInterceptor` 保护，访问前必须登录。
- Controller 直接返回 JPA 实体列表，没有单独的响应 DTO。
- 数据表结构不在仓库内维护，`ddl-auto=none`，需要数据库侧预先建表。
- 该模块与真实指数接口完全独立，互不影响。

---

### 4.5 真实房价指数模块（realdata）

#### 职责

从国家统计局公开数据接口获取 70 个大中城市商品住宅销售价格指数，做内存缓存、字段组装、排序和上游故障降级。

#### 关键文件

| 文件 | 作用 |
| --- | --- |
| [RealHousePriceController.java](houseprice/src/main/java/com/cloud/houseprice/realdata/RealHousePriceController.java) | `GET /api/house-prices/real` |
| [NbsHousePriceService.java](houseprice/src/main/java/com/cloud/houseprice/realdata/NbsHousePriceService.java) | 缓存、组装、过滤、降级 |
| [NbsHousePriceClient.java](houseprice/src/main/java/com/cloud/houseprice/realdata/NbsHousePriceClient.java) | 统计局 HTTP 客户端 |
| [NbsProperties.java](houseprice/src/main/java/com/cloud/houseprice/realdata/NbsProperties.java) | `houseprice.nbs.*` 配置绑定 |
| [NbsApiModels.java](houseprice/src/main/java/com/cloud/houseprice/realdata/NbsApiModels.java) | 上游请求/响应 record |
| [RealHousePriceResponse.java](houseprice/src/main/java/com/cloud/houseprice/realdata/RealHousePriceResponse.java) | 对外响应 |
| [CityHousePriceIndex.java](houseprice/src/main/java/com/cloud/houseprice/realdata/CityHousePriceIndex.java) | 单城市指数 |

#### 接口

```http
GET /api/house-prices/real
GET /api/house-prices/real?city=重庆
GET /api/house-prices/real?city=<城市编码>
```

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `city` | 否 | 城市中文名（包含匹配）或城市编码（精确匹配） |

响应结构：

```json
{
  "source": "国家统计局",
  "month": "2026年10月",
  "monthCode": "202610",
  "fetchedAt": "2026-12-07T16:00:00+08:00",
  "cities": [
    {
      "cityCode": "500000",
      "cityName": "重庆",
      "newHomeMom": 99.5,
      "newHomeYoy": 97.8,
      "secondHandMom": 99.1,
      "secondHandYoy": 96.9
    }
  ]
}
```

指数含义：以 100 为基准，高于 100 表示上涨，低于 100 表示下跌。环比为「上月 = 100」，同比为「上年同月 = 100」。这是价格指数，不是具体房源成交价或每平方米均价。

#### 上游客户端

`NbsHousePriceClient` 使用 Spring `RestClient`，构造时配置：

| 配置 | 值 |
| --- | --- |
| Base URL | `houseprice.nbs.base-url`，默认 `https://data.stats.gov.cn` |
| User-Agent | 浏览器 UA，降低被站点拒绝的概率 |
| Referer | `houseprice.nbs.page-referer` |
| Accept-Language | `zh-CN,zh;q=0.9` |
| 连接超时 | 默认 5 秒 |
| 读取超时 | 默认 20 秒 |

上游接口（站点内部 AJAX 接口，无官方文档）：

| 用途 | 方法与路径 |
| --- | --- |
| 查询指数数据 | `POST /dg/website/publicrelease/web/external/stream/esData` |
| 查询城市目录 | `GET /dg/website/publicrelease/web/external/getDasByDaCatalogId?daCid=...` |

查询请求包含：

- 数据集 ID `cid`；
- 四个指标 ID：新建商品住宅环比/同比、二手住宅环比/同比；
- 城市目录 ID；
- `showType=2`：返回时间范围末尾月份的城市截面；
- 12 个月日期范围；
- 根节点 ID。

#### 月份回溯策略

统计局通常月中才发布上月数据，客户端从「上一个自然月」开始，最多向前回溯 3 个月：

```text
for monthsBack in 1..3:
    end   = 当前月 - monthsBack
    start = end - 11 个月
    dateRange = start(yyyyMM) + "MM-" + end(yyyyMM) + "MM"
    请求 esData
    如果任一城市任一指标有非空值 → 返回该响应
否则 → 502 UPSTREAM_ERROR「近 3 个月均未返回有效房价数据」
```

#### 服务层缓存

```text
getLatest(city)
  → getLatestCached()
      - 读取 volatile Snapshot
      - 未过期（默认 360 分钟）→ 直接返回
      - 进入 synchronized 双重检查
      - 刷新成功 → 写 Snapshot(response, Instant.now())
      - 刷新失败且存在旧 Snapshot → 记 warn，返回旧数据
      - 无旧缓存 → BusinessException(UPSTREAM_ERROR)
  → 传入 city 时按中文名包含或城市编码过滤
```

特点：

- 每实例独立内存缓存，不是 Redis 共享缓存。
- 冷启动后首次请求需要访问上游，通常 2–3 秒；之后命中本地缓存。
- 上游故障时优先返回旧快照，提升可用性。
- 同步块保证同一实例内不会并发重复刷新。

#### 数据组装

1. 遍历上游返回的城市列表。
2. 把每个 `values[]` 按指标 `_id` 放入 Map。
3. 从第一个有值的指标中提取月份编码与月份名称。
4. 用城市目录接口返回的中文名映射城市编码；映射失败时降级为上游英文名或编码。
5. 解析四个指数为 `BigDecimal`，非法值返回 `null`。
6. 使用 `Collator.getInstance(Locale.CHINA)` 按中文城市名排序。
7. 包装为不可变 `List.copyOf(cities)`。

城市目录失败只记 warn，不影响主数据返回。

#### 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `houseprice.nbs.base-url` | `https://data.stats.gov.cn` | 统计局站点地址 |
| `houseprice.nbs.page-referer` | 统计局页面地址 | 请求 Referer |
| `houseprice.nbs.dataset-id` | 固定值 | 70 城住宅销售价格指数数据集 |
| `houseprice.nbs.root-id` | 固定值 | 数据根节点 |
| `houseprice.nbs.city-catalog-id` | 固定值 | 70 城地区目录 |
| `houseprice.nbs.new-home-mom-id` | 固定值 | 新建商品住宅环比指标 |
| `houseprice.nbs.new-home-yoy-id` | 固定值 | 新建商品住宅同比指标 |
| `houseprice.nbs.second-hand-mom-id` | 固定值 | 二手住宅环比指标 |
| `houseprice.nbs.second-hand-yoy-id` | 固定值 | 二手住宅同比指标 |
| `houseprice.nbs.cache-minutes` | 360 | 内存缓存分钟数 |
| `houseprice.nbs.connect-timeout-seconds` | 5 | 连接超时 |
| `houseprice.nbs.read-timeout-seconds` | 20 | 读取超时 |

固定 ID 的具体值见
[application-example.properties](houseprice/src/main/resources/application-example.properties)。
如果统计局站点改版，需要重新抓取并更新这些 ID。

#### 错误处理

| 场景 | 行为 |
| --- | --- |
| HTTP 调用异常/超时 | 包装为 502 `UPSTREAM_ERROR` |
| 上游返回空数据 | 502 |
| 城市目录失败 | 仅 warn，使用英文名降级 |
| 已有旧缓存但刷新失败 | 返回旧缓存，记 warn |
| 指数值非法 | 该字段置 `null`，不影响整条响应 |
| 没有有效月份 | 502 |

---

### 4.6 个人学习站模块（已拆分至 `site/` 项目）

#### 位置与运行形态

| 项 | 值 |
| --- | --- |
| 代码位置 | [`site/`](site/README.md) |
| Java 包 | `com.cloud.site` |
| 应用端口 | `8090` |
| 管理端口 | `8091`（仅容器内网） |
| 依赖 | Spring Web MVC、Thymeleaf、CommonMark、Actuator |
| 不依赖 | JPA、MySQL、Redis、Spring Security |
| 容器 | `cloudfly-site`，见 [`site/docker-compose.yml`](site/docker-compose.yml) |
| 发布 | [`.github/workflows/deploy-site.yml`](.github/workflows/deploy-site.yml) |
| 备案号 | ICP：`粤ICP备2026200568号`；公安联网备案按 Host 区分（.cn `44030002021683` / .com `44030002021684`），由 `SiteProfile` 提供 |

#### 职责

提供站点首页、学习板块页、Markdown 文章页。旧版 Demo 地址跳转
（`/house-price.html` 等）已移到统一 Nginx 入口，由 301 规则处理。

#### 关键文件

| 文件 | 作用 |
| --- | --- |
| [HomeController.java](site/src/main/java/com/cloud/site/HomeController.java) | 首页 `/`、`/index.html` |
| [NoteController.java](site/src/main/java/com/cloud/site/NoteController.java) | 板块页与文章页 |
| [NoteService.java](site/src/main/java/com/cloud/site/NoteService.java) | Markdown 扫描、解析、渲染 |
| [Note.java](site/src/main/java/com/cloud/site/Note.java) | 单篇笔记 record |
| [SiteSections.java](site/src/main/java/com/cloud/site/SiteSections.java) | 四个学习板块元数据 |
| [SiteSection.java](site/src/main/java/com/cloud/site/SiteSection.java) | 板块 record |
| [SiteProfile.java](site/src/main/java/com/cloud/site/SiteProfile.java) | 站点名、昵称、邮箱、GitHub、标语、备案号 |
| [SiteModelAdvice.java](site/src/main/java/com/cloud/site/SiteModelAdvice.java) | 向模板注入公共变量 |

#### 页面路由

| 路径 | 处理 | 内容 |
| --- | --- | --- |
| `/`、`/index.html` | `HomeController.home` | 首页：学习方向、最近 4 篇笔记、云端项目、关于 |
| `/notes/{section}` | `NoteController.section` | 板块页，展示该板块全部笔记 |
| `/notes/{section}/{slug}` | `NoteController.article` | Markdown 文章页 |

统一 Nginx 的旧地址兼容：

```text
/house-price.html      -> 301 /cloud/house-price/house-price.html
/real-house-price.html -> 301 /cloud/house-price/real-house-price.html
/login.html            -> 301 /cloud/house-price/login.html
/register.html         -> 301 /cloud/house-price/register.html
```

#### 学习板块

`SiteSections` 在构造时硬编码四个板块：

| key | 标题 | 说明 | Demo 链接 |
| --- | --- | --- | --- |
| `android` | 安卓 Framework | Binder、SystemServer、AMS、PMS、WMS、HAL | 无 |
| `ai` | AI 学习 | LLM、Prompt、RAG、Agent、Eval | 无 |
| `cloud` | 云端开发 | Linux、ECS、RDS、Docker、Nginx、HTTPS | `/cloud/house-price/index.html` |
| `others` | 其他 | 工具、效率、读书、方法论 | 无 |

每个板块包含：`key`、`title`、`subtitle`、`description`、`icon`、`topics`、`demoUrl`。

`NoteController` 会用 `sections.find(section)` 校验路径中的板块，未找到直接 404。

#### Markdown 加载与渲染

`NoteService` 在 `@PostConstruct` 时一次性加载：

```text
loadNotes()
  for section in SiteSections.all():
      resolver.getResources("classpath*:notes/{section.key}/*.md")
      for resource:
          slug = 文件名去掉 .md
          读取 UTF-8 文本
          parse(section, slug, raw)
          加入列表与索引 noteIndex["{section}/{slug}"]
  按 date 倒序、title 升序排序
  notes = List.copyOf(loaded)
```

`parse` 流程：

1. 统一换行符 `\r\n` / `\r` → `\n`。
2. 去除 UTF-8 BOM。
3. 如果以 `---\n` 开头，解析 front matter：
   - 逐行按第一个 `:` 分割；
   - 只支持简单的 `key: value`，不解析数组/嵌套结构；
   - 遇到 `\n---\n` 结束。
4. 去掉正文开头的一级或二级标题（避免与文章页标题重复）。
5. CommonMark + GFM Tables 渲染为 HTML。
6. 读取 `title`、`date`、`summary`、`tags`：
   - `title` 缺失时使用 slug；
   - `date` 缺失或非法时使用 `1970-01-01`；
   - `tags` 按逗号分割并 trim。
7. 构造 `Note`。

#### 笔记 front matter 格式

```markdown
---
title: SSH 远程登录
date: 2026-08-04
summary: SSH 登录与常用配置
tags: linux,ssh
---

正文 Markdown。
```

新增笔记只需在 `site/src/main/resources/notes/{section}/` 下新建 `.md` 文件，然后重新打包部署。应用运行期间不会热加载。

#### 模板与公共变量

- `templates/index.html`：首页，使用 `fragments/site.html` 的 header/footer 片段。
- `templates/notes/section.html`：板块页，左侧笔记列表 + 右侧学习路线/Demo 侧栏。
- `templates/notes/article.html`：文章页，面包屑 + 标题 + `th:utext` 渲染的 HTML 正文。
- `SiteModelAdvice` 只对 `HomeController` 和 `NoteController` 注入：
  - `siteName`、`nickname`、`email`、`github`、`tagline`、`icp`、`mpsUrl`、`mpsNumber`、`currentYear`。
- `SiteProfile` 的值是硬编码的展示信息，修改站点名称/联系方式/备案号需要改 Java 源码并重新打包。
- 页脚 `templates/fragments/site.html` 展示「粤ICP备2026200568号」与按域名区分的公安联网备案号及图标，分别链接到工信部、公安备案查询。

#### 当前笔记数量

`site/src/main/resources/notes/` 下现有 14 篇 Markdown：

- `android/roadmap.md`
- `ai/roadmap.md`
- `cloud/` 11 篇（crontab、docker-nginx-https、ecs、firewall、log、network-port、oss、process、rds、security-group、ssh）
- `others/roadmap.md`

#### 独立部署

```bash
cd site
docker compose up -d --build
```

- 容器名 `cloudfly-site`，宿主机端口只绑定 `127.0.0.1:8090`；
- 健康检查请求 `127.0.0.1:8091/actuator/health`；
- 不需要 Redis/MySQL，新增笔记后重建镜像即可；
- GitHub Actions 使用 `.github/workflows/deploy-site.yml`，需要 `SITE_DEPLOY_PATH`。

#### 局限

- 启动时全量加载，笔记数量大时启动内存和耗时会增加。
- 没有分页、全文搜索、标签筛选、草稿、热更新。
- front matter 解析器非常简化，不支持多行值、引号、列表。
- 文章 HTML 通过 `th:utext` 输出，笔记来源受信任（仓库内文件），未做 HTML 清洗。

---

### 4.7 前端静态页面模块

#### 职责

拆分后，前端资源按应用归位：

- 房价 Demo 的页面、样式和脚本仍在 `houseprice`，统一放在
  `static/cloud/house-price/` 下；
- 学习站的模板与静态资源在 `site` 项目；
- 两边都没有前端构建步骤，浏览器直接加载。

#### 目录

**房价 Demo（houseprice）**

```text
houseprice/src/main/resources/static/cloud/house-price/
├── index.html               # Demo 首页
├── login.html               # 登录页
├── register.html            # 注册页
├── house-price.html         # 本地测试数据查询
├── real-house-price.html    # 70 城真实指数
├── app.css                  # Demo 视觉体系
├── auth.js                  # 登录/注册/登出/顶部用户态
├── house-price.js           # 测试数据表格
└── real-house-price.js      # 真实指数表格
```

Demo 页面使用相对路径引用 `app.css`、`auth.js` 等，因此整个 Demo 可以通过
Nginx 的 `/cloud/house-price/` 前缀整体转发，不需要额外暴露根路径静态文件。

**学习站（site）**

```text
site/src/main/resources/
├── templates/
│   ├── index.html
│   ├── fragments/site.html
│   └── notes/{section,article}.html
└── static/
    ├── css/site.css
    ├── js/site.js
    ├── favicon.svg
    └── robots.txt
```

学习站和 Demo 的页脚都展示 ICP 备案号 `粤ICP备2026200568号` 与按域名区分的公安联网备案号（带备案图标）。

#### 页面说明

| 页面 | 主要内容 | 依赖脚本 |
| --- | --- | --- |
| Demo 首页 | Hero、功能区、CTA、登录态用户区 | `auth.js` |
| 登录页 | 表单、错误提示、登录成功跳转真实指数页 | `auth.js` |
| 注册页 | 昵称/用户名/密码/确认密码、前端一致性校验 | `auth.js` |
| 测试数据页 | 关键词过滤、刷新、表格、401 跳登录 | `auth.js` + `house-price.js` |
| 真实指数页 | 城市搜索、刷新、涨跌颜色/箭头、数据来源 | `auth.js` + `real-house-price.js` |

#### JS 模块行为

**auth.js**

- `request(url, options)`：`fetch` 封装，`credentials: "same-origin"`，解析 JSON/文本，非 2xx 抛错。
- `showMessage` / `setLoading`：表单消息与按钮状态。
- `refreshHeader`：调用 `/api/auth/me`，成功显示昵称/用户名与退出按钮，失败显示登录/注册链接。
- `bindLoginForm`：提交 `/api/auth/login`，成功后跳转 `/cloud/house-price/real-house-price.html`。
- `bindRegisterForm`：校验两次密码一致、长度 ≥ 8，提交 `/api/auth/register`，成功后跳登录页。
- 通过 `window.HousePriceAuth` 暴露给页面内联脚本。

**house-price.js**

- 请求 `/api/house-prices`，401 跳登录页。
- `normalize` 兼容数组、`data`、`content`、`records` 等返回结构。
- 前端按关键词过滤城市/区域/小区/地址。
- 渲染 5 列表格：城市、区域、小区、参考单价、数据时间。
- 失败时显示表格消息，提示检查后端。

**real-house-price.js**

- 请求 `/api/house-prices/real`，401 跳登录页。
- 渲染月份标题、数据来源、抓取时间。
- 城市关键词按 `cityName` 包含或 `cityCode` 精确过滤。
- 指数单元格按 >100 上涨、<100 下跌、=100 持平设置样式与箭头。
- 支持刷新与清空。

**site.js**

- 学习站移动端菜单展开/收起。

#### 设计说明

- 所有页面都是原生 HTML/CSS/JS，无 npm、打包器、框架或组件库。
- 请求同源，不使用 CORS；Cookie 由浏览器自动携带。
- Demo 页面使用 `app.css`，学习站使用 `site.css`，两套视觉体系互不复用。
- 页面中的 `minlength` 与后端规则存在轻微不一致，见 11.4。

---

### 4.8 数据访问与存储模块

#### 职责

定义 MySQL 实体与 Repository，封装 Redis 会话与限流读写。

#### MySQL 表

| 表 | 实体 | 用途 |
| --- | --- | --- |
| `users` | `User` | 用户账号、密码哈希、昵称、时间戳 |
| `house_prices` | `HousePrice` | 本地演示房价数据 |

JPA 配置：

| 配置 | 值 | 说明 |
| --- | --- | --- |
| `spring.jpa.hibernate.ddl-auto` | `none` | 应用不建表/不改表 |
| `spring.jpa.open-in-view` | `false` | 避免视图层持有 Session |
| `spring.jpa.show-sql` | `${JPA_SHOW_SQL:true}` | 生产建议 false |

表结构推断：

```sql
users (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  username VARCHAR(50) NOT NULL UNIQUE,
  password_hash VARCHAR(255) NOT NULL,
  nickname VARCHAR(50),
  created_at DATETIME NOT NULL,
  updated_at DATETIME NOT NULL
);

house_prices (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  city VARCHAR(255) NOT NULL,
  district VARCHAR(255) NOT NULL,
  community VARCHAR(255) NOT NULL,
  area DECIMAL(10,2) NOT NULL,
  room_count INT,
  total_price DECIMAL(12,2) NOT NULL,
  unit_price DECIMAL(12,2) NOT NULL,
  trade_date DATE,
  created_at DATETIME
);
```

> 注意：仓库内没有建表 SQL 或迁移脚本，上述结构仅由实体注解推断，实际数据库以 RDS 为准。

#### Repository

`UserRepository`：

```java
Optional<User> findByUsername(String username);
```

`HousePriceRepository`：

```java
List<HousePrice> findByDistrict(String district);
List<HousePrice> findByDistrictAndCommunityContaining(
        String district, String community);
```

#### Redis Key 设计

| Key 模式 | 值 | TTL | 用途 |
| --- | --- | --- | --- |
| `session:{sessionId}` | userId | 1800s | 登录会话 |
| `rate:register:ip:{sha256}` | 计数 | 3600s | 注册限流，上限 5 |
| `rate:login:request:ip:{sha256}` | 计数 | 900s | 登录请求限流，上限 30 |
| `rate:login:failure:ip:{sha256}` | 计数 | 900s | 登录失败计数，上限 10 |

#### 连接与超时

| 项 | 值 | 说明 |
| --- | --- | --- |
| Hikari 池上限 | `${DB_POOL_SIZE:5}` | 每实例 5，三实例约 15 |
| Redis 命令超时 | 2s | 故障时快速失败 |
| Redis 连接超时 | 2s | 避免健康检查长时间阻塞 |
| Redis SSL | `${REDIS_SSL:false}` | 云 Redis TLS 时开启 |

#### 状态边界

| 状态 | 存放位置 | 是否跨实例共享 |
| --- | --- | --- |
| 登录 Session | Redis | 是 |
| 限流计数 | Redis | 是 |
| 用户与房价业务数据 | MySQL | 是 |
| NBS 房价指数快照 | 应用内存 | 否，每实例独立 |
| 静态页面与资源 | 镜像/classpath | 每实例相同 |

---

### 4.9 部署与运行模块

#### 职责

两个应用分别构建镜像并独立运行：

- `houseprice`：三实例 + Redis，提供 API、登录与真实房价指数；
- `site`：单实例，提供学习站页面；
- 前置统一 Nginx 提供 HTTPS、路径分流和 Demo 负载均衡。

#### 关键文件

| 文件 | 作用 |
| --- | --- |
| [houseprice/Dockerfile](houseprice/Dockerfile) | Demo 多阶段构建镜像 |
| [houseprice/docker-compose.yml](houseprice/docker-compose.yml) | Demo 三应用实例 + Redis |
| [houseprice/.env.example](houseprice/.env.example) | Demo 环境变量模板 |
| [site/Dockerfile](site/Dockerfile) | 学习站多阶段构建镜像 |
| [site/docker-compose.yml](site/docker-compose.yml) | 学习站单实例 |
| [deploy/nginx/cloudfly.conf](deploy/nginx/cloudfly.conf) | 统一入口：路径分流 |
| [deploy/setup-nginx-https.sh](deploy/setup-nginx-https.sh) | 证书检查 + 统一入口安装 |
| [deploy/README.md](deploy/README.md) | 域名、证书与安装说明 |
| [houseprice/deploy/monitoring/](houseprice/deploy/monitoring/) | 健康告警脚本与 systemd timer |
| [houseprice/deploy/backup/](houseprice/deploy/backup/) | Redis / RDS 备份恢复 |

#### Dockerfile

```text
阶段一：maven:3.9-eclipse-temurin-17
  WORKDIR /build
  COPY pom.xml
  RUN mvn -B -DskipTests dependency:go-offline
  COPY src ./src
  RUN mvn -B -DskipTests package

阶段二：eclipse-temurin:17-jre
  WORKDIR /app
  ENV TZ=Asia/Shanghai
  ENV SERVER_ADDRESS=0.0.0.0
  ENV SERVER_PORT=8080
  ENV JAVA_OPTS=...
  RUN 创建非 root 用户 app
  COPY --from=build /build/target/*.jar /app/app.jar
  RUN chown -R app:app /app
  USER app
  EXPOSE 8080
  ENTRYPOINT sh -c "exec java $JAVA_OPTS -jar /app/app.jar"
```

设计要点：

- 先复制 `pom.xml` 下载依赖，利用 Docker 层缓存。
- 镜像内完成 Maven 打包，CI 和服务器不需要预装 Maven。
- 非 root 运行，降低容器逃逸风险。
- `JAVA_OPTS` 包含：
  - `-XX:MaxRAMPercentage=75`
  - `-XX:+ExitOnOutOfMemoryError`
  - `-Duser.timezone=Asia/Shanghai`
  - `-Dfile.encoding=UTF-8`

#### 学习站 Dockerfile

[`site/Dockerfile`](site/Dockerfile) 与 Demo 同构，差异只有运行参数：

| 项 | 值 |
| --- | --- |
| 构建阶段 | `maven:3.9-eclipse-temurin-17` |
| 运行阶段 | `eclipse-temurin:17-jre` |
| 应用端口 | `8090` |
| 管理端口 | `8091` |
| 非 root 用户 | `app` |
| JVM | `MaxRAMPercentage=75`、`ExitOnOutOfMemoryError` |
| 时区 | `Asia/Shanghai` |

#### Docker Compose

使用 YAML 锚点复用应用配置：

```yaml
x-app-common: &app-common
  image: houseprice:latest
  restart: unless-stopped
  mem_limit: 768m
  cpus: 1.0
  environment: &app-environment
    ...
  healthcheck:
    test: ["CMD", "curl", "-fsS", "http://127.0.0.1:8081/actuator/health"]
    interval: 30s
    timeout: 5s
    retries: 3
    start_period: 60s
  depends_on:
    redis:
      condition: service_healthy
```

服务：

| 服务 | 镜像/构建 | 宿主机端口 | INSTANCE_ID | 说明 |
| --- | --- | --- | --- | --- |
| `app` | `build: .` | `127.0.0.1:${APP_PORT:-8080}:8080` | `app1` | 保留构建入口 |
| `app2` | `houseprice:latest` | `127.0.0.1:8081:8080` | `app2` | 复用镜像 |
| `app3` | `houseprice:latest` | `127.0.0.1:8082:8080` | `app3` | 复用镜像 |
| `redis` | `redis:7-alpine` | 不发布 | - | Session/限流 |

资源与持久化：

| 服务 | 内存 | CPU | 额外配置 |
| --- | --- | --- | --- |
| app | 768 MB | 1.0 | JVM 堆约 75% 容器内存 |
| redis | 128 MB | 0.5 | `appendonly yes`、`maxmemory 96mb`、`allkeys-lru` |

- Redis 数据卷：`redis-data:/data`。
- 网络：`houseprice-net` bridge。
- 日志：`json-file`，单文件 10 MB，保留 3 个。
- 三个应用都只绑定回环地址，公网必须经过 Nginx。
- 应用依赖 Redis healthy 后启动。

#### 学习站 Compose

| 服务 | 镜像/构建 | 宿主机端口 | 说明 |
| --- | --- | --- | --- |
| `site` | `build: .` | `127.0.0.1:8090:8090` | 单实例，无 Redis/MySQL |

- 容器名 `cloudfly-site`；
- 内存 384 MB，CPU 0.5；
- 健康检查：`127.0.0.1:8091/actuator/health`；
- 网络 `cloudfly-site-net`，不加入 Demo 网络。

#### Nginx 统一入口（推荐）

拆分后使用仓库根目录的 [`deploy/nginx/cloudfly.conf`](deploy/nginx/cloudfly.conf)，
包含两个 upstream：

```nginx
upstream cloudfly_site {
    server 127.0.0.1:8090;
    keepalive 16;
}

upstream houseprice_backend {
    least_conn;
    server 127.0.0.1:8080 max_fails=3 fail_timeout=10s;
    server 127.0.0.1:8081 max_fails=3 fail_timeout=10s;
    server 127.0.0.1:8082 max_fails=3 fail_timeout=10s;
    keepalive 32;
}
```

路径分流：

| 路径 | 上游 |
| --- | --- |
| `/api/` | houseprice |
| `/cloud/house-price/` | houseprice |
| `/swagger-ui/`、`/swagger-ui.html`、`/v3/api-docs`、`/webjars/` | houseprice |
| `/`、`/notes/**`、`/css/site.css`、`/js/site.js`、`/favicon.svg`、`/robots.txt` | site |
| `/house-price.html`、`/real-house-price.html`、`/login.html`、`/register.html` | 301 到 `/cloud/house-price/...` |

域名与证书（SNI）：

| Host | server 块 | 证书 |
| --- | --- | --- |
| `cloudfly-dev.cn`、`www.cloudfly-dev.cn` | 443 ssl | `/etc/ssl/cloudfly/cloudfly-dev.cn/fullchain.pem` + `privkey.pem` |
| `cloudfly-dev.com`、`www.cloudfly-dev.com` | 443 ssl | `/etc/ssl/cloudfly/cloudfly-dev.com/fullchain.pem` + `privkey.pem` |
| `47.119.118.213`、未知 Host | 443 ssl `default_server` | `/etc/ssl/cloudfly/fullchain.pem` + `privkey.pem`（自签） |

公共路径分流放在 [`deploy/nginx/snippets/cloudfly-locations.conf`](deploy/nginx/snippets/cloudfly-locations.conf)，
由每个 443 server 块 include；`server_tokens`、TLS 协议、Session 缓存等公共设置放在
[`deploy/nginx/snippets/cloudfly-server-common.conf`](deploy/nginx/snippets/cloudfly-server-common.conf)。

> Demo 不再维护独立的 Nginx 配置；统一入口是唯一配置来源。安装脚本会把旧的
> `sites-enabled/houseprice*` 移到 `/etc/nginx/sites-disabled/`，避免
> `default_server` 冲突。

HTTP 80：

- 一个 `default_server` 处理 IP / 未知 Host，`301` 到 `https://cloudfly-dev.cn$request_uri`；
  使用固定域名而不是 `$host`，避免 Host 头伪造导致开放重定向。
- `cloudfly-dev.cn` / `www`、`cloudfly-dev.com` / `www` 各自有 80 server 块，
  保留 `/.well-known/acme-challenge/`，其他请求 `301` 到各自的 `https://$host$request_uri`。
- 因为 server_name 精确匹配这两个域名，`$host` 在域名块内是受控值。

HTTPS 443：

- 一个 `default_server`（IP / 未知 Host）使用自签证书，作为回退。
- 两个域名各自一个 `server` 块，通过 SNI 选择自己的证书；
  这两个块不声明 `default_server`。
- 每个 443 块都 include `cloudfly-server-common.conf`，其中包含安全头、日志、
  `client_max_body_size` 以及 `cloudfly-locations.conf` 的路径分流。
- `server_tokens off`、TLS 1.2 / 1.3、SSL Session 缓存 10 MB / 超时 1 天等
  公共设置放在 `cloudfly.conf` 的 http 级。
- 安全头：
  - `X-Content-Type-Options: nosniff`
  - `X-Frame-Options: SAMEORIGIN`
  - `Referrer-Policy: strict-origin-when-cross-origin`
  - HSTS 仍保持注释状态；确认证书续期和两个域名都稳定后再启用。
- 反向代理：
  - `proxy_http_version 1.1` + `Connection ""` + `keepalive` 复用上游连接。
  - `Host $host`、`X-Real-IP $remote_addr`。
  - `X-Forwarded-For $remote_addr` 覆盖客户端值，防伪造 IP。
  - `X-Forwarded-Proto`、`X-Forwarded-Host`、`X-Forwarded-Port`。
  - `proxy_next_upstream error timeout http_502 http_503 http_504`。
  - 连接超时 5s，读取超时 60s。

#### 安装脚本

仓库根目录的 [`deploy/setup-nginx-https.sh`](deploy/setup-nginx-https.sh)：

1. 要求 root（`sudo bash ...`）。
2. 创建 `/etc/ssl/cloudfly` 与 `/var/www/html`。
3. 检查 `cloudfly-dev.cn` 与 `cloudfly-dev.com` 的 Nginx 证书是否存在；
   缺失时打印安装示例并退出。
4. 默认自签证书不存在时生成 825 天证书，CN 与 SAN 为公网 IP。
5. 安装两个 snippet 到 `/etc/nginx/snippets/`，安装 `cloudfly.conf` 到
   `sites-available/cloudfly`，软链到 `sites-enabled`。
6. 把 `sites-enabled/houseprice*`（包括旧的 `.disabled` 文件）移动到
   `/etc/nginx/sites-disabled/`。注意不能只在 `sites-enabled` 内改名，否则仍会被
   `include /etc/nginx/sites-enabled/*` 加载，导致两个 `default_server` 冲突。
7. `nginx -t` 校验后 `systemctl reload nginx`。
8. 输出两个域名、IP 回退地址、两个应用的启动命令与安全组提示。

#### 环境变量

| 变量 | 必填 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `SERVER_ADDRESS` | 容器必填 | `127.0.0.1` | 容器内必须 `0.0.0.0` |
| `SERVER_PORT` | 否 | `8080` | 应用端口 |
| `FORWARD_HEADERS_STRATEGY` | 否 | `none` | 可信 Nginx 后改 `native` |
| `DB_URL` | 是（compose） | 项目内 RDS 地址 | JDBC 连接串 |
| `DB_USERNAME` | 是（compose） | `dev` | 数据库用户 |
| `DB_PASSWORD` | 是 | 无 | 数据库密码 |
| `DB_POOL_SIZE` | 否 | `5` | 每实例 Hikari 上限 |
| `REDIS_HOST` | 否 | `localhost` / compose `redis` | Redis 地址 |
| `REDIS_PORT` | 否 | `6379` | Redis 端口 |
| `REDIS_PASSWORD` | 是 | 无 | Redis 密码 |
| `REDIS_SSL` | 否 | `false` | 云 Redis TLS |
| `JPA_SHOW_SQL` | 否 | `true` | 生产建议 `false` |
| `MANAGEMENT_PORT` | 否 | `8081` | Actuator 端口 |
| `MANAGEMENT_ADDRESS` | 否 | `0.0.0.0` | 管理端口监听地址 |
| `INSTANCE_ID` | 否 | `app1` | 实例标识 |
| `APP_PORT` | 否 | `8080` | compose 映射端口 |

学习站（`site/`）只使用以下变量：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `SERVER_ADDRESS` | `127.0.0.1` | 容器内 `0.0.0.0` |
| `SERVER_PORT` | `8090` | 学习站端口 |
| `FORWARD_HEADERS_STRATEGY` | `native`（compose） | 前置统一 Nginx |
| `MANAGEMENT_PORT` | `8091` | Actuator 端口 |
| `MANAGEMENT_ADDRESS` | `0.0.0.0` | Actuator 监听地址 |

#### 部署方式

| 方式 | 适用场景 | 说明 |
| --- | --- | --- |
| `cd houseprice && docker compose up -d --build` | Demo 完整环境 | 三实例 + Redis |
| `cd site && docker compose up -d --build` | 学习站 | 单实例，无 Redis/MySQL |
| 只运行应用容器 | 已有云 Redis/RDS | 手动 `docker run` 注入环境变量 |
| `./mvnw spring-boot:run` | 本地开发调试 | 需要本机 MySQL/Redis 可用 |
| CI/CD 滚动发布 | 生产更新 | 两个 workflow 分别重建 Demo / site |

统一 Nginx 入口安装：

```bash
cd /home/joker/linux-server-learning
sudo bash deploy/setup-nginx-https.sh
```

更完整的步骤见 [houseprice/DEPLOY.md](houseprice/DEPLOY.md) 与 [site/README.md](site/README.md)。

---

### 4.10 监控与可观测性模块

#### 职责

暴露健康检查与指标，提供实例标识，并通过轻量脚本在异常时告警。

#### Actuator 配置

| 配置 | 值 |
| --- | --- |
| `management.server.port` | `${MANAGEMENT_PORT:8081}` |
| `management.server.address` | `${MANAGEMENT_ADDRESS:0.0.0.0}` |
| 暴露端点 | `health,info,metrics,prometheus` |
| 健康详情 | `never`（不向调用方展示组件细节） |
| 指标标签 | `application=cloudfly-houseprice` |

端点：

```text
/actuator/health
/actuator/metrics
/actuator/prometheus
```

学习站（`site/`）：

- 管理端口 `8091`，暴露 `health,info`；
- 容器名 `cloudfly-site`；
- 健康检查请求 `127.0.0.1:8091/actuator/health`；
- 不采集 Prometheus 指标。

部署约束：

- 两个应用的管理端口都只在容器内网监听。
- Compose 不发布 8081 / 8091。
- Nginx 不代理 8081 / 8091。
- 因此公网无法直接访问指标。

#### 健康检查

Compose 每 30 秒请求一次：

```text
http://127.0.0.1:8081/actuator/health
```

- 超时 5 秒。
- 连续 3 次失败标记 unhealthy。
- 启动宽限期 60 秒。
- Demo 默认健康检查同时覆盖 MySQL 与 Redis；Redis 停机时快速返回 503。
- 学习站的健康检查不依赖外部组件；其容器由 `cloudfly-site` 单独检查。

> Docker 不会因为容器 unhealthy 自动重启；`restart: unless-stopped` 只处理进程退出。需要自动拉起时应增加 autoheal 或 systemd timer。

#### 实例标识

`InstanceIdFilter` 给所有响应加：

```text
X-Instance: app1 / app2 / app3
```

用途：

- 验证 Nginx `least_conn` 是否均匀。
- 故障时确认请求落到哪个实例。
- 压测脚本统计实例分布。

#### 轻量告警脚本

`houseprice/deploy/monitoring/health-alert.sh` 检查：

| 检查项 | 规则 |
| --- | --- |
| 容器状态 | `app`、`app2`、`app3`、`redis` 必须 `healthy` 或 `running` |
| 学习站容器 | `cloudfly-site` 必须 `healthy` 或 `running` |
| 公网 HTTPS | `https://127.0.0.1/` 必须返回 200（忽略证书校验，默认落到学习站） |
| 磁盘 | 根分区使用率 ≥ 80% 告警 |
| 内存 | 宿主机内存使用率 ≥ 85% 告警 |

告警策略：

- 状态文件：默认 `/tmp/cloudfly-health-state`。
- 只在状态从正常变为异常、或从异常恢复时发送 webhook。
- 默认 payload 为钉钉文本机器人格式：

```json
{
  "msgtype": "text",
  "text": {
    "content": "告警内容"
  }
}
```

- `ALERT_WEBHOOK` 为空时只输出到标准输出。
- 使用 `jq` 构造 JSON，`curl` 发送，超时 5 秒。

#### systemd 单元

- `health-alert.service`：
  - `Type=oneshot`
  - `User=joker`
  - `WorkingDirectory` 指向项目目录
  - 读取 `houseprice/deploy/monitoring/alert.env`
  - 执行 `health-alert.sh`
- `health-alert.timer`：
  - 开机 2 分钟后首次执行
  - 之后每分钟执行一次
  - `WantedBy=timers.target`

运行用户需要在 `docker` 组中。

#### 可选 Prometheus/Grafana

当前未部署。未来可在 `houseprice-net` 中抓取：

```yaml
scrape_configs:
  - job_name: houseprice
    metrics_path: /actuator/prometheus
    static_configs:
      - targets: ["app:8081", "app2:8081", "app3:8081"]
```

建议关注的指标：

- `http_server_requests_seconds_*`
- `jvm_memory_used_bytes`
- `hikaricp_connections_*`
- `up`

---

### 4.11 备份与恢复模块

#### 职责

备份 Redis 的 RDB 快照，提供恢复流程；说明 RDS 备份由云平台负责。

#### 关键文件

| 文件 | 作用 |
| --- | --- |
| [houseprice/scripts/redis_backup.sh](houseprice/scripts/redis_backup.sh) | Redis RDB 备份 |
| [houseprice/deploy/backup/README.md](houseprice/deploy/backup/README.md) | 备份、恢复演练、云 Redis 迁移 |

#### 备份流程

```text
1. 备份目录默认 ~/redis-backups，权限 700
2. docker compose exec -T redis redis-cli BGSAVE
3. 最多轮询 30 秒，等待 rdb_bgsave_in_progress = 0
4. docker cp houseprice-redis:/data/dump.rdb redis-YYYYMMDD-HHMMSS.rdb
5. chmod 600
6. 按修改时间倒序保留最近 RETENTION 份（默认 14）
7. 如果设置了 OSS_BUCKET 且安装了 ossutil → 上传到 OSS
```

可配置环境变量：

| 变量 | 默认值 |
| --- | --- |
| `REDIS_BACKUP_DIR` | `~/redis-backups` |
| `REDIS_BACKUP_RETENTION` | `14` |
| `REDIS_CONTAINER` | `houseprice-redis` |
| `OSS_BUCKET` | 空（不上传） |
| `OSS_PREFIX` | `redis` |

#### 恢复流程

```text
1. docker compose stop redis
2. 清空数据卷（会删除当前 Redis 数据）
3. docker cp 备份文件回 houseprice-redis:/data/dump.rdb
4. docker compose start redis
5. docker compose exec -T redis redis-cli PING
6. 应用通过 Lettuce 自动重连
7. 检查 /actuator/health
```

恢复会清空当前会话和限流数据，用户需要重新登录，应在维护窗口执行。

#### RDS 备份

- 由阿里云 RDS 自动备份/恢复控制台完成。
- 建议确认自动备份开启、保留天数合理，并定期做恢复演练。
- 应用不持有 RDS 管理凭据，不执行数据库备份。

#### 局限

- 单容器 Redis 只能防进程故障，不能防整台 ECS 故障。
- 生产建议使用阿里云 Redis 主从/集群/多可用区，并配置 `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`、`REDIS_SSL=true`。

---

### 4.12 压测模块

#### 职责

用纯 Python 标准库对负载均衡入口做并发压测，验证吞吐、延迟、错误率和实例分布。

#### 关键文件

[houseprice/scripts/load_test.py](houseprice/scripts/load_test.py)

#### 命令行参数

| 参数 | 默认值 | 说明 |
| --- | --- | --- |
| `--base` | `https://127.0.0.1` | 负载均衡入口 |
| `--requests` | `600` | 总请求数 |
| `--concurrency` | `60` | 并发线程数 |
| `--user` | `loadtest_demo` | 测试用户名 |
| `--password` | `LoadTest123!` | 测试用户密码 |
| `--paths` | `/cloud/house-price/index.html`、`/api/house-prices/real`、`/api/auth/me` | 逗号分隔的 Demo 路径 |
| `--warmup-ports` | `8080,8081,8082` | 直连预热实例端口，留空跳过 |
| `--timeout` | `20.0` | 单请求超时秒数 |

#### 执行流程

```text
1. 打印测试参数
2. 尝试登录测试用户
   - 失败则注册；注册返回 409 也继续尝试登录
   - 从 Set-Cookie 提取 SESSION_ID
3. 按 --warmup-ports 直连各实例请求 /api/house-prices/real
   预热每个实例的 NBS 内存缓存
4. ThreadPoolExecutor 按并发数提交请求
   路径按索引轮询分配
5. 汇总：
   - 总耗时
   - 吞吐 req/s
   - 成功率
   - 状态码分布
   - p50/p95/p99/max 延迟
   - X-Instance 分布
   - 前几个错误
```

#### 设计说明

- HTTPS 使用 `ssl._create_unverified_context()`，适配自签证书。
- 每个请求新建连接并关闭，不复用 Keep-Alive，测得更保守。
- 测试用户和 Session 会残留，文档提示按需清理。
- 历史压测结果与故障演练记录见 [houseprice/DISTRIBUTED.md](houseprice/DISTRIBUTED.md)。

---

### 4.13 CI/CD 模块

#### 职责

在 GitHub Actions 中分别完成两个应用的编译、镜像构建、推送阿里云 ACR，并 SSH 到 ECS 发布：

- `deploy.yml`：房价 Demo，滚动重建 `app` / `app2` / `app3`；
- `deploy-site.yml`：学习站，重建 `site` 容器。

#### 关键文件

| 文件 | 位置 |
| --- | --- |
| `.github/workflows/deploy.yml` | 仓库根目录，Demo 发布 |
| `.github/workflows/deploy-site.yml` | 仓库根目录，学习站发布 |
| [houseprice/CI_CD.md](houseprice/CI_CD.md) | 配置与 Secrets 说明 |
| [site/README.md](site/README.md) | 学习站部署说明 |

#### 触发条件

```yaml
on:
  push:
    branches: [main]
    paths:
      - 'houseprice/**'
      - '.github/workflows/deploy.yml'
  workflow_dispatch:
```

- push 到 `main` 且改动 `houseprice/**` 或 workflow 本身。
- 支持手动触发。
- `concurrency.group = houseprice-deploy`，不取消进行中的部署。

#### 构建与发布流程

```text
1. checkout
2. setup-java 17 (temurin)，缓存 Maven，依赖路径 houseprice/pom.xml
3. working-directory: houseprice
   bash ./mvnw -B -DskipTests package
4. docker/login-action 登录 ACR
5. docker/build-push-action：
   context: ./houseprice
   file: ./houseprice/Dockerfile
   push: true
   tags: <ACR>/<namespace>/houseprice:<sha>
         <ACR>/<namespace>/houseprice:latest
6. appleboy/ssh-action 连接 ECS：
   - cd 部署目录
   - docker login ACR
   - docker pull <image>:<sha>
   - docker tag <image>:<sha> houseprice:latest
   - for service in app app2 app3:
       docker compose up -d --no-build --force-recreate $service
       最多 30 次、每次 2 秒检查容器健康
       未 healthy 则输出最近 50 行日志并失败
   - docker compose ps
   - 最多 30 次 curl -ksf https://127.0.0.1/cloud/house-price/index.html 健康检查
```

#### 学习站发布流程

```text
1. checkout
2. setup-java 17，缓存 Maven，依赖路径 site/pom.xml
3. working-directory: site
   bash ./mvnw -B -DskipTests package
4. 登录 ACR
5. docker/build-push-action：
   context: ./site
   file: ./site/Dockerfile
   tags: <ACR>/<namespace>/cloudfly-site:<sha>
         <ACR>/<namespace>/cloudfly-site:latest
6. SSH 到 ECS：
   - cd $SITE_DEPLOY_PATH
   - docker pull / tag cloudfly-site:latest
   - docker compose up -d --no-build --force-recreate site
   - 等待 healthy
   - curl http://127.0.0.1:8090/
```

触发路径为 `site/**` 与 `.github/workflows/deploy-site.yml`，与 Demo 的
`houseprice/**` 互不影响。

#### Secrets

| Secret | 说明 |
| --- | --- |
| `ACR_REGISTRY` | ACR registry 地址 |
| `ACR_NAMESPACE` | ACR 命名空间 |
| `ACR_USERNAME` | ACR 登录用户名 |
| `ACR_PASSWORD` | ACR 登录密码 |
| `ECS_HOST` | ECS 公网 IP |
| `ECS_USER` | SSH 用户 |
| `ECS_SSH_KEY` | SSH 私钥全文 |
| `ECS_HOST_FINGERPRINT` | ECS 主机指纹 |
| `ECS_DEPLOY_PATH` | Demo 目录 |
| `SITE_DEPLOY_PATH` | 学习站目录，例如 `/home/joker/linux-server-learning/site` |

#### 安全与运维注意

- 托管 runner 的出口 IP 动态，安全组开放 22 端口范围较宽。
- 更安全的方案是 ECS 上安装 self-hosted runner，由 runner 主动拉取任务，不需要开放入站 SSH。
- Demo 滚动发布一次只替换一个实例，另外两个继续提供服务。
- 学习站单实例发布，重建期间首页会短暂不可用；内容站可接受，若需零停机可扩为两实例。
- Demo 发布最后通过公网 HTTPS 请求 `/cloud/house-price/index.html` 做端到端健康检查。

---

### 4.14 文档与测试模块

#### 文档

| 文档 | 内容 |
| --- | --- |
| [houseprice/README.md](houseprice/README.md) | Demo 功能、接口、本地运行与文档索引 |
| [site/README.md](site/README.md) | 学习站定位、目录、笔记、Docker、Nginx、CI、备案号 |
| [houseprice/DEPLOY.md](houseprice/DEPLOY.md) | Demo 的 Docker/Compose、环境变量、上云检查、HTTPS、真实数据、健康检查 |
| [houseprice/DISTRIBUTED.md](houseprice/DISTRIBUTED.md) | 无状态设计、三实例、负载均衡、压测结果、局限与下一步 |
| [houseprice/CI_CD.md](houseprice/CI_CD.md) | Demo 与学习站的 Actions → ACR → ECS 流程、Secrets、SSH 方案 |
| [houseprice/deploy/monitoring/README.md](houseprice/deploy/monitoring/README.md) | 指标端点、告警脚本、systemd timer、Prometheus 方案 |
| [houseprice/deploy/backup/README.md](houseprice/deploy/backup/README.md) | Redis 备份/恢复、RDS 备份、云 Redis 迁移 |
| [deploy/README.md](deploy/README.md) | 域名、证书、统一 Nginx 安装与验证 |
| [deploy/nginx/cloudfly.conf](deploy/nginx/cloudfly.conf) | 统一入口路径分流 |

#### 测试

当前有两个 Spring 上下文测试：

```java
@SpringBootTest
class HousepriceApplicationTests {
    @Test
    void contextLoads() {
    }
}

@SpringBootTest
class SiteApplicationTests {
    @Test
    void contextLoads() {
    }
}
```

两个测试都可以直接运行：

- `houseprice` 的测试配置在 `houseprice/src/test/resources/application.properties`，
  使用内存 H2 代替 RDS；Redis 连接工厂懒加载，冒烟测试不会实际连接；
- `site` 无外部依赖，启动时会加载 14 篇 Markdown。

建议补充的测试方向：

| 方向 | 示例 |
| --- | --- |
| 认证 | 注册参数校验、重复用户名、BCrypt 登录、Session 过期 |
| 限流 | Lua 计数窗口、429 边界、登录成功清零失败计数 |
| 异常 | 各 Controller 的 400/401/409/415/500 响应结构 |
| 真实数据 | 城市过滤、缓存命中、上游失败返回旧快照、空数据 502 |
| 笔记 | front matter 解析、BOM/换行处理、标题去重、日期排序 |
| Web | MockMvc 验证受保护接口与拦截器行为 |
| 静态页面 | 关键页面 200、旧地址 301、页脚备案号 |
| 学习站 | 首页/板块/文章 200、front matter 解析、备案号渲染 |

---

## 5. 关键请求链路

### 5.1 用户注册

```text
Browser
  │ POST /api/auth/register {username, password, nickname}
  ▼
AuthController
  │ 1. @Valid 校验 DTO
  │ 2. IP → SHA-256 → Redis 注册计数
  │ 3. 超过 5 次/小时 → 429
  │ 4. 用户名小写、昵称 trim、密码字节数校验
  ▼
UserService.create
  │ 5. 格式校验、密码 8–72 字节
  │ 6. 查询用户名是否存在 → 409
  │ 7. BCrypt 编码
  │ 8. saveAndFlush
  ▼
MySQL users
  │ 9. 唯一索引兜底并发注册
  ▼
UserResponse {id, username, nickname}
```

### 5.2 用户登录

```text
Browser
  │ POST /api/auth/login {username, password}
  ▼
AuthController
  │ 1. IP 哈希 → 登录请求限流 30/15min
  │ 2. 用户名格式 + 密码长度校验
  │ 3. 查询失败计数，≥10 → 429
  ▼
UserService.login
  │ 4. 按小写用户名查 MySQL
  │ 5. BCrypt.matches
  ├─ 失败 → Redis 失败计数 +1 → 401
  └─ 成功 → 删除失败计数
  ▼
Redis
  │ 6. session:{sessionId} = userId，TTL 1800s
  ▼
Browser
  │ 7. Set-Cookie: SESSION_ID=...; HttpOnly; SameSite=Lax; ...
  └─ 8. UserResponse
```

### 5.3 受保护 API 请求

```text
Browser（自动携带 SESSION_ID Cookie）
  │ GET /api/house-prices/real
  ▼
Nginx
  │ 1. 选择 least_conn 实例
  │ 2. 覆盖 X-Forwarded-For，设置 X-Forwarded-Proto
  ▼
SessionAuthInterceptor
  │ 3. 读取 Cookie SESSION_ID
  │ 4. Redis 查询 session:{id}
  ├─ 缺失/失效 → ResponseStatusException(401)
  └─ 有效 → 放行
  ▼
RealHousePriceController
  │ 5. 调用 NbsHousePriceService
  ▼
RealHousePriceResponse
  │ 6. JSON 返回，响应头带 X-Instance
```

### 5.4 真实房价指数刷新与降级

```text
GET /api/house-prices/real?city=重庆
  ▼
NbsHousePriceService.getLatest
  │ 1. 读取 volatile Snapshot
  ├─ 未过期 → 直接使用
  └─ 过期/为空
       ▼
     synchronized 双重检查
       │ 2. 再次检查
       │ 3. client.fetchLatest()
       │    - 从上一个自然月向前最多 3 个月
       │    - POST /stream/esData
       │    - 无数据则继续回溯
       │ 4. client.fetchCityList()
       │    - GET /getDasByDaCatalogId
       │    - 失败则英文名降级
       │ 5. 组装 CityHousePriceIndex 列表
       │ 6. 中文 Collator 排序
       │ 7. 写 Snapshot
       ├─ 成功 → 返回新数据
       └─ 失败
            ├─ 有旧 Snapshot → warn + 返回旧数据
            └─ 无旧 Snapshot → 502 UPSTREAM_ERROR
  ▼
按 city 参数过滤后返回
```

### 5.5 Markdown 笔记加载与渲染（site 应用）

```text
应用启动
  ▼
NoteService.@PostConstruct
  │ 1. 遍历四个 SiteSection
  │ 2. 扫描 classpath*:notes/{section}/*.md
  │ 3. 读取 UTF-8
  │ 4. 统一换行、去 BOM
  │ 5. 解析 front matter
  │ 6. 去掉正文首个一/二级标题
  │ 7. CommonMark + Tables 渲染 HTML
  │ 8. 构建 noteIndex
  │ 9. 按日期倒序、标题升序排序
  ▼
GET /notes/cloud/{slug}
  ▼
NoteController
  │ 10. 校验 section 是否存在
  │ 11. noteService.find(section, slug)
  ├─ 不存在 → 404
  └─ 存在 → model + notes/article.html
```

### 5.6 发布与滚动更新

```text
git push main（houseprice/** 变更）
  ▼
GitHub Actions
  │ 1. Maven 打包
  │ 2. docker build
  │ 3. push ACR :sha + :latest
  ▼
SSH ECS
  │ 4. docker login ACR
  │ 5. docker pull :sha
  │ 6. docker tag :sha houseprice:latest
  │ 7. app → 等待 healthy
  │ 8. app2 → 等待 healthy
  │ 9. app3 → 等待 healthy
  │ 10. curl https://127.0.0.1/cloud/house-price/index.html 健康检查
  ▼
Nginx 继续向前两个健康实例转发
```

### 5.7 监控告警

```text
systemd timer（每分钟）
  ▼
health-alert.sh
  │ 1. docker compose ps + docker inspect
  │    - app / app2 / app3 / redis
  │ 2. curl -ks https://127.0.0.1/
  │ 3. df / 检查磁盘
  │ 4. free 检查内存
  │ 5. 读取 /tmp/cloudfly-health-state
  ├─ 状态未变化 → 只输出日志
  ├─ 正常 → 异常 → 发送告警
  └─ 异常 → 正常 → 发送恢复通知
```

---

## 6. 数据模型与存储设计

### 6.1 MySQL

| 表 | 主键 | 唯一约束 | 主要字段 |
| --- | --- | --- | --- |
| `users` | `id` | `username` | `password_hash`、`nickname`、`created_at`、`updated_at` |
| `house_prices` | `id` | 无 | `city`、`district`、`community`、`area`、`room_count`、`total_price`、`unit_price`、`trade_date`、`created_at` |

### 6.2 Redis

| Key | 类型 | TTL | 写入方 | 读取方 |
| --- | --- | --- | --- | --- |
| `session:{id}` | String | 1800s | `AuthController.login` | `AuthController.me`、`SessionAuthInterceptor` |
| `rate:register:ip:{hash}` | String | 3600s | `AuthController.register` | 同左 |
| `rate:login:request:ip:{hash}` | String | 900s | `AuthController.login` | 同左 |
| `rate:login:failure:ip:{hash}` | String | 900s | `AuthController.login` | 同左 |

### 6.3 内存状态

| 状态 | 位置 | 生命周期 | 说明 |
| --- | --- | --- | --- |
| NBS 快照 | `NbsHousePriceService.snapshot` | 应用进程生命周期，逻辑过期 360 分钟 | 每实例独立 |
| 笔记索引 | `NoteService.noteIndex` | 应用启动时构建 | 只读 |
| 笔记列表 | `NoteService.notes` | 应用启动时构建 | 只读、已排序 |

### 6.4 无状态边界

可以水平扩展的部分：

- 认证：Session 在 Redis，任意实例可校验。
- 限流：计数在 Redis，多实例共享。
- 业务数据：MySQL。
- 学习站：本身无状态，页面与静态资源随镜像分发。
- Demo 页面与静态资源：随镜像分发。

不能完全共享的部分：

- NBS 指数缓存：每实例独立，冷启动会重复请求上游。
- 笔记内容：随 site 镜像打包，更新需要重新发布。
- 两个应用是独立进程，学习站不参与 Demo 的 Redis/MySQL 状态。

---

## 7. 安全设计

### 7.1 认证与会话

| 措施 | 实现 |
| --- | --- |
| 密码存储 | BCrypt（`BCryptPasswordEncoder`） |
| 密码长度 | 注册 8–72 字节；登录只要求非空且 ≤72 字节 |
| Session ID | 32 字节 `SecureRandom`，Base64URL |
| Session 存储 | Redis，TTL 1800 秒 |
| Cookie | `HttpOnly`、`SameSite=Lax`、`Path=/`、按需 `Secure` |
| 会话失效 | 登出删除；`me` 发现用户不存在时删除 |
| 拦截范围 | `/api/house-prices` 与 `/api/house-prices/**` |

### 7.2 限流

| 对象 | 窗口 | 上限 | Key |
| --- | --- | --- | --- |
| 注册 | 1 小时 | 5 | `rate:register:ip:{hash}` |
| 登录请求 | 15 分钟 | 30 | `rate:login:request:ip:{hash}` |
| 登录失败 | 15 分钟 | 10 | `rate:login:failure:ip:{hash}` |

- 使用 Lua 脚本原子 `INCR` + 首次 `EXPIRE`。
- 客户端 IP 先 SHA-256，再拼 Key。
- 登录成功后删除失败计数。

### 7.3 传输与代理

- Nginx 终止 TLS，启用 TLS 1.2/1.3。
- 两个域名使用阿里云签发的受信任证书（按 SNI 选择）；IP 回退仍使用自签证书。
- HSTS 保持注释，待域名证书续期流程稳定后再启用。
- 安全响应头：`nosniff`、`SAMEORIGIN`、`strict-origin-when-cross-origin`。
- Nginx 覆盖 `X-Forwarded-For`，防止客户端伪造来源 IP。
- 应用默认 `FORWARD_HEADERS_STRATEGY=none`，不信任客户端转发头；前置可信 Nginx 后改 `native`。

### 7.4 错误信息

- 全局异常处理器只向客户端返回错误码和可读消息。
- 未知异常记录完整日志，客户端只看到「服务器内部错误」。
- 登录失败不区分「用户不存在」和「密码错误」。

### 7.5 其他

- 容器以非 root 用户运行。
- 密码通过环境变量注入，`.env` 已被 `.gitignore` 忽略。
- 源码仓库中不提交真实密码。
- 静态页面与 API 同源，未开启 CORS。

### 7.6 已知安全边界

- 没有 Spring Security 过滤链，也没有 CSRF Token；当前依赖 `SameSite=Lax` 和同源请求。
- 没有账户锁定、验证码、找回密码、邮箱验证。
- 没有细粒度角色/权限，所有登录用户能力相同。
- 文章正文通过 `th:utext` 输出，安全性依赖笔记文件可信。
- Session 无滑动续期，30 分钟后需要重新登录。
- 登录页前端 `minlength=6` 与注册页 8 位不一致。

---

## 8. 可靠性与性能设计

### 8.1 应用层无状态

- Session、限流计数外置到 Redis。
- 业务数据在 RDS。
- 没有本地文件上传或实例绑定状态。
- 因此 Nginx 不需要 sticky session。

### 8.2 负载均衡与故障转移

| 机制 | 配置 |
| --- | --- |
| 算法 | `least_conn`（Demo 三实例） |
| 失败摘除 | `max_fails=3 fail_timeout=10s` |
| 重试 | `proxy_next_upstream error timeout http_502 http_503 http_504` |
| 连接复用 | Demo `keepalive 32`；site `keepalive 16` |
| 健康检查 | 容器 30s/次，3 次失败 unhealthy |
| 学习站 | 单实例，不参与 `least_conn`；重建期间短暂不可用 |

### 8.3 超时与降级

| 依赖 | 超时 | 降级 |
| --- | --- | --- |
| MySQL | Hikari 默认 | 请求失败，返回 500 |
| Redis | 命令 2s / 连接 2s | 健康检查 503，认证请求失败 |
| NBS 上游 | 连接 5s / 读取 20s | 有旧缓存返回旧数据，否则 502 |
| Nginx → 应用 | 连接 5s / 读取 60s | Demo 切换下一个实例；site 单实例直接返回 502 |

### 8.4 资源限制

| 服务 | 内存 | CPU | JVM/Redis |
| --- | --- | --- | --- |
| app ×3 | 768 MB/实例 | 1.0/实例 | `MaxRAMPercentage=75`，堆约 576 MB |
| site | 384 MB | 0.5 | `MaxRAMPercentage=75` |
| redis | 128 MB | 0.5 | `maxmemory 96mb`、`allkeys-lru` |

### 8.5 发布可靠性

- Demo 滚动重建，一次一个实例；site 单实例重建。
- 每个实例最多等待 60 秒变 healthy。
- 失败时输出最近 50 行日志并中止发布。
- Demo 发布完成后对公网 HTTPS 做端到端检查；site 发布检查 `127.0.0.1:8090/`。

### 8.6 性能特征

- 首页/笔记页：由 site 应用提供，内存数据 + Thymeleaf 渲染，无数据库查询。
- 测试房价接口：单表 JPA 查询。
- 真实房价接口：默认命中本地内存缓存；缓存过期时同步刷新，可能阻塞该实例的并发请求。
- 历史压测（拆分前同宿主三实例，`/` 与 `/notes/cloud` 当时也由 Demo 应用提供）：
  - 600 请求 / 60 并发：约 146 req/s，100% 成功，X-Instance 分布 189/212/199。
  - 停掉 app2：300 请求 / 30 并发，100% 成功，流量自动切到 app1/app3。
  - 结论：单机增加 JVM 实例只分摊连接与隔离进程，不增加总 CPU；真正扩容需要多节点 + 云负载均衡。
- 拆分后再次压测时，`/`、`/notes/cloud` 会落到 site 单实例；Demo 的 API 与
  `/cloud/house-price/` 页面仍由三实例分担，统计口径需要分开看。

### 8.7 当前可靠性边界

| 组件 | 状态 | 风险 |
| --- | --- | --- |
| Nginx | 单机单进程 | 宿主机故障即入口不可用 |
| Redis | 单容器 | 整机故障会丢失会话/限流 |
| MySQL | RDS 单实例 | 依赖云平台高可用与备份策略 |
| Demo 应用 | 单机三实例 | 同宿主 CPU/内存故障影响全部实例 |
| 学习站 | 单机单实例 | 重建或宿主机故障时首页不可用 |
| NBS 缓存 | 每实例内存 | 冷启动重复请求上游，实例间可能短暂不一致 |

---

## 9. 配置说明

### 9.1 主配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `${SERVER_PORT:8080}` | 应用端口 |
| `server.address` | `${SERVER_ADDRESS:127.0.0.1}` | 监听地址 |
| `server.forward-headers-strategy` | `${FORWARD_HEADERS_STRATEGY:none}` | 转发头信任策略 |
| `spring.datasource.url` | 项目内 RDS 地址 | JDBC URL |
| `spring.datasource.username` | `${DB_USERNAME:dev}` | 数据库用户 |
| `spring.datasource.password` | `${DB_PASSWORD}` | 数据库密码 |
| `spring.datasource.hikari.maximum-pool-size` | `${DB_POOL_SIZE:5}` | 连接池上限 |
| `spring.data.redis.host` | `${REDIS_HOST:localhost}` | Redis 主机 |
| `spring.data.redis.port` | `${REDIS_PORT:6379}` | Redis 端口 |
| `spring.data.redis.password` | `${REDIS_PASSWORD}` | Redis 密码 |
| `spring.data.redis.ssl.enabled` | `${REDIS_SSL:false}` | Redis TLS |
| `spring.data.redis.timeout` | `2s` | 命令超时 |
| `spring.data.redis.connect-timeout` | `2s` | 连接超时 |
| `spring.jpa.hibernate.ddl-auto` | `none` | 不自动建表 |
| `spring.jpa.open-in-view` | `false` | 关闭 OSIV |
| `spring.jpa.show-sql` | `${JPA_SHOW_SQL:true}` | SQL 日志 |
| `management.server.port` | `${MANAGEMENT_PORT:8081}` | Actuator 端口 |
| `management.server.address` | `${MANAGEMENT_ADDRESS:0.0.0.0}` | Actuator 监听地址 |
| `management.endpoints.web.exposure.include` | `health,info,metrics,prometheus` | 暴露端点 |
| `management.endpoint.health.show-details` | `never` | 健康详情 |
| `management.metrics.tags.application` | `cloudfly-houseprice` | 指标标签 |
| `site.instance-id` | `${INSTANCE_ID:app1}` | 实例标识 |

### 9.2 NBS 配置

见本文 4.5 节的「配置项」表。

### 9.3 环境变量

见本文 4.9 节的「环境变量」表，以及 12.4 节的环境变量汇总。

### 9.4 配置优先级

Spring Boot 标准优先级，从高到低大致为：

1. 命令行参数；
2. 环境变量；
3. `application.properties`；
4. 代码默认值。

因此容器部署时优先使用环境变量覆盖，不需要修改镜像内配置文件。

### 9.5 学习站配置

学习站的配置在 [`site/src/main/resources/application.properties`](site/src/main/resources/application.properties)：

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `${SERVER_PORT:8090}` | 学习站端口 |
| `server.address` | `${SERVER_ADDRESS:127.0.0.1}` | 监听地址 |
| `server.forward-headers-strategy` | `${FORWARD_HEADERS_STRATEGY:none}` | 前置 Nginx 时 `native` |
| `management.server.port` | `${MANAGEMENT_PORT:8091}` | Actuator 端口 |
| `management.server.address` | `${MANAGEMENT_ADDRESS:0.0.0.0}` | Actuator 监听地址 |
| `management.endpoints.web.exposure.include` | `health,info` | 暴露端点 |

没有数据源、Redis、JPA、NBS 配置；备案号在 `SiteProfile` 中维护。

---

## 10. 运维手册索引

| 主题 | 文档/位置 |
| --- | --- |
| 学习站部署、笔记、备案号 | [site/README.md](site/README.md) |
| Demo 首次部署、环境变量、上云检查 | [houseprice/DEPLOY.md](houseprice/DEPLOY.md) |
| Demo 三实例、负载均衡、故障演练、压测结果 | [houseprice/DISTRIBUTED.md](houseprice/DISTRIBUTED.md) |
| GitHub Actions、ACR、ECS Secrets | [houseprice/CI_CD.md](houseprice/CI_CD.md) |
| Actuator、告警脚本、systemd timer | [houseprice/deploy/monitoring/README.md](houseprice/deploy/monitoring/README.md) |
| Redis 备份恢复、RDS 备份、云 Redis | [houseprice/deploy/backup/README.md](houseprice/deploy/backup/README.md) |
| 统一 Nginx 安装、域名与证书 | [deploy/README.md](deploy/README.md) |
| 压测 | [houseprice/scripts/load_test.py](houseprice/scripts/load_test.py) |
| Demo 项目入口 | [houseprice/README.md](houseprice/README.md) |

常用命令：

```bash
# Demo 构建并启动
cd houseprice
docker compose up -d --build
docker compose ps
docker compose logs -f app

# 学习站构建并启动
cd site
docker compose up -d --build
docker compose ps
docker compose logs -f site

# 健康检查
docker exec houseprice-app curl -s http://127.0.0.1:8081/actuator/health
docker exec cloudfly-site curl -s http://127.0.0.1:8091/actuator/health

# 统一 Nginx 安装/更新
cd ..
sudo bash deploy/setup-nginx-https.sh

# 压测（脚本在 houseprice/scripts）
python3 houseprice/scripts/load_test.py --base https://127.0.0.1 \
  --requests 600 --concurrency 60

# Redis 备份
cd houseprice
./houseprice/scripts/redis_backup.sh
```

---

## 11. 已知限制与改进建议

### 11.1 测试覆盖不足

当前只有 `contextLoads()` 冒烟测试。

**建议**：

- 为 `AuthController` 补 MockMvc 测试；
- 用 Testcontainers 或 mock 覆盖 Redis/MySQL；
- 为 `NbsHousePriceService` 的缓存与降级写单元测试；
- 为 `NoteService` 的 front matter 解析写纯单元测试；
- 为 `GlobalExceptionHandler` 写响应结构测试。

### 11.2 NBS 缓存未跨实例共享

三个实例各自维护内存快照，冷启动会重复请求上游，实例间也可能出现短暂数据不一致。

**建议**：

- 把快照写入 Redis，设置相同的 6 小时 TTL；
- 或使用分布式锁控制刷新，避免缓存击穿；
- 至少保留当前“旧快照降级”策略。

### 11.3 IP 回退仍使用自签证书

两个域名已使用受信任的 Nginx 证书；`47.119.118.213` 和未知 Host 仍由
自签证书的 `default_server` 兜底，浏览器访问 IP 时会提示证书不受信任。
公网 IP 在 `deploy/nginx/cloudfly.conf` 中写死；生成自签证书时可用
`PUBLIC_IP` 环境变量覆盖，但 Nginx 配置中的 IP 仍需同步修改。

**建议**：

- 如果不再需要 IP 回退，可以移除自签 server 块和对应证书；
- 两个域名证书续期稳定后，再启用 HSTS；
- 保持 `PUBLIC_IP` 与 Nginx 配置同步，或改为模板渲染。

### 11.4 前端校验不一致

- 登录页密码 `minlength=6`；
- 注册页密码 `minlength=8`；
- 后端登录只要求非空且不超过 72 字节。

**建议**：统一提示与校验策略；如果兼容旧账号，至少在登录页说明。

### 11.5 无数据库迁移脚本

`ddl-auto=none`，仓库中没有建表 SQL、Flyway 或 Liquibase。

**建议**：引入迁移工具，至少提交 `V1__init.sql`，保证新环境可重复初始化。

### 11.6 CI workflow 位置

两个 workflow 都位于仓库根目录 `.github/workflows/`，不在各自应用目录内：

- `deploy.yml`：`working-directory: houseprice`，构建上下文 `./houseprice`；
- `deploy-site.yml`：`working-directory: site`，构建上下文 `./site`。

**建议**：在文档和后续重构中保持路径一致；如果仓库结构调整，需要同步修改
`paths`、`working-directory`、`context`、`file`。

### 11.7 单机高可用边界

当前是单台 ECS 上运行 Nginx、Redis、三个 Demo 实例和一个学习站实例。
任何宿主机级故障都会导致整体不可用。

**建议**：

- Nginx：云 CLB/SLB，或 keepalived + 多台 Nginx；
- Redis：云 Redis 主从/集群/多可用区；
- MySQL：确认 RDS 高可用与备份策略，做恢复演练；
- 应用：多台 ECS 或多节点容器平台，前置云负载均衡；
- 学习站：内容站可接受短暂不可用；若要求零停机，可扩为两实例并加入 upstream。

### 11.8 其他可改进点

- 笔记加载在启动时全量完成，笔记增多后可考虑懒加载或构建期预渲染。
- 测试房价接口直接返回实体，建议增加响应 DTO，避免实体字段变化直接影响 API。
- 登录 Session 没有滑动续期，可考虑活动时延长 TTL。
- 健康检查 `show-details=never` 适合对外，但内部排障时可临时开启。
- 告警脚本状态文件在 `/tmp`，重启后丢失状态，可能重复发送一次告警；可迁到持久目录。

---

## 12. 附录

### 12.1 API 一览

| 方法 | 路径 | 认证 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/auth/register` | 否 | 注册，IP 限流 5 次/小时 |
| POST | `/api/auth/login` | 否 | 登录，请求/失败限流 |
| GET | `/api/auth/me` | 是 | 当前用户 |
| POST | `/api/auth/logout` | 否 | 登出并清除 Cookie |
| GET | `/api/house-prices` | 是 | 本地测试房价 |
| GET | `/api/house-prices/real` | 是 | 70 城真实房价指数 |

Swagger UI 与 OpenAPI JSON 由 springdoc 默认路径提供（项目未自定义路径）。

### 12.2 页面路由一览

| 路径 | 上游 | 类型 | 说明 |
| --- | --- | --- | --- |
| `/`、`/index.html` | site | Thymeleaf | 学习站首页 |
| `/notes/{section}` | site | Thymeleaf | 板块页 |
| `/notes/{section}/{slug}` | site | Thymeleaf | 文章页 |
| `/cloud/house-price/index.html` | houseprice | 静态 | Demo 首页 |
| `/cloud/house-price/login.html` | houseprice | 静态 | 登录页 |
| `/cloud/house-price/register.html` | houseprice | 静态 | 注册页 |
| `/cloud/house-price/house-price.html` | houseprice | 静态 | 测试数据 |
| `/cloud/house-price/real-house-price.html` | houseprice | 静态 | 真实指数 |
| `/api/**` | houseprice | REST | 认证与房价接口 |
| `/house-price.html` | Nginx | 301 | 旧地址跳转 |
| `/real-house-price.html` | Nginx | 301 | 旧地址跳转 |
| `/login.html` | Nginx | 301 | 旧地址跳转 |
| `/register.html` | Nginx | 301 | 旧地址跳转 |

### 12.3 Redis Key 一览

| Key | TTL | 用途 |
| --- | --- | --- |
| `session:{sessionId}` | 1800s | 登录会话 |
| `rate:register:ip:{sha256}` | 3600s | 注册限流 |
| `rate:login:request:ip:{sha256}` | 900s | 登录请求限流 |
| `rate:login:failure:ip:{sha256}` | 900s | 登录失败计数 |

### 12.4 环境变量一览

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `SERVER_ADDRESS` | `127.0.0.1` | 监听地址，容器内 `0.0.0.0` |
| `SERVER_PORT` | `8080` | 应用端口 |
| `FORWARD_HEADERS_STRATEGY` | `none` | 转发头策略 |
| `DB_URL` | 项目内 RDS 地址 | JDBC URL |
| `DB_USERNAME` | `dev` | 数据库用户 |
| `DB_PASSWORD` | 无 | 数据库密码 |
| `DB_POOL_SIZE` | `5` | 连接池上限 |
| `REDIS_HOST` | `localhost` | Redis 主机 |
| `REDIS_PORT` | `6379` | Redis 端口 |
| `REDIS_PASSWORD` | 无 | Redis 密码 |
| `REDIS_SSL` | `false` | Redis TLS |
| `JPA_SHOW_SQL` | `true` | SQL 日志 |
| `MANAGEMENT_PORT` | `8081` | Actuator 端口 |
| `MANAGEMENT_ADDRESS` | `0.0.0.0` | Actuator 监听地址 |
| `INSTANCE_ID` | `app1` | 实例标识 |
| `APP_PORT` | `8080` | compose 映射端口 |
| `ALERT_WEBHOOK` | 空 | 告警 webhook |
| `DISK_THRESHOLD` | `80` | 磁盘告警阈值（%） |
| `MEM_THRESHOLD` | `85` | 内存告警阈值（%） |
| `ALERT_STATE_FILE` | `/tmp/cloudfly-health-state` | 告警状态文件 |
| `REDIS_BACKUP_DIR` | `~/redis-backups` | 备份目录 |
| `REDIS_BACKUP_RETENTION` | `14` | 备份保留份数 |
| `REDIS_CONTAINER` | `houseprice-redis` | Redis 容器名 |
| `OSS_BUCKET` | 空 | OSS Bucket |
| `OSS_PREFIX` | `redis` | OSS 前缀 |

学习站使用 `SERVER_PORT=8090`、`MANAGEMENT_PORT=8091`，不读取数据库/Redis 变量；
完整说明见 [site/README.md](site/README.md)。

### 12.5 文档索引

- [houseprice/README.md](houseprice/README.md)：Demo 入口、接口与本地运行
- [site/README.md](site/README.md)：学习站独立应用说明
- [houseprice/DEPLOY.md](houseprice/DEPLOY.md)：Demo 部署与上云
- [houseprice/DISTRIBUTED.md](houseprice/DISTRIBUTED.md)：分布式与负载均衡
- [houseprice/CI_CD.md](houseprice/CI_CD.md)：CI/CD 配置（含学习站发布）
- [houseprice/deploy/monitoring/README.md](houseprice/deploy/monitoring/README.md)：监控告警
- [houseprice/deploy/backup/README.md](houseprice/deploy/backup/README.md)：备份恢复
- [deploy/README.md](deploy/README.md)：统一 Nginx、域名与证书
- [deploy/nginx/cloudfly.conf](deploy/nginx/cloudfly.conf)：统一 Nginx 入口
- [deploy/setup-nginx-https.sh](deploy/setup-nginx-https.sh)：统一入口安装脚本

---

*本文档基于当前仓库代码与配置整理，后续架构调整时应同步更新。*
