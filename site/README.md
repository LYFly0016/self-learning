# Cloudfly 学习站（site）

「Cloudfly学习总结」个人学习站，已从 `houseprice` 项目拆分为独立应用。

## 1. 定位

- 展示 Android Framework、AI、云端开发和其他学习笔记。
- 首页、板块页和 Markdown 文章页。
- 不依赖 MySQL、Redis，启动快、故障面小。
- 房价 Demo 仍在 `../houseprice/`，通过 Nginx 按路径分流访问。

## 2. 技术栈

| 分类 | 选择 |
| --- | --- |
| 语言 | Java 17 |
| 框架 | Spring Boot 4.1.1、Spring MVC |
| 模板 | Thymeleaf |
| Markdown | CommonMark 0.24.0 + GFM Tables |
| 健康检查 | Actuator |
| 构建 | Maven Wrapper |
| 运行 | Docker / Docker Compose |
| 入口 | Nginx（与房价 Demo 共用） |

没有 JPA、MySQL、Redis、登录认证依赖。

## 3. 目录结构

```text
site/
├── pom.xml
├── mvnw / mvnw.cmd / .mvn/
├── Dockerfile
├── docker-compose.yml
├── README.md
└── src/
    ├── main/java/com/cloud/site/
    │   ├── SiteApplication.java
    │   ├── HomeController.java
    │   ├── NoteController.java
    │   ├── NoteService.java
    │   ├── Note.java
    │   ├── SiteSection.java
    │   ├── SiteSections.java
    │   ├── SiteProfile.java
    │   └── SiteModelAdvice.java
    ├── main/resources/
    │   ├── application.properties
    │   ├── notes/{android,ai,cloud,others}/*.md
    │   ├── static/{css/site.css,js/site.js,favicon.svg,robots.txt}
    │   └── templates/{index.html,fragments,notes}
    └── test/java/com/cloud/site/SiteApplicationTests.java
```

## 4. 页面路由

| 路径 | 说明 |
| --- | --- |
| `/`、`/index.html` | 首页 |
| `/notes/{section}` | 板块页，`section` 为 `android` / `ai` / `cloud` / `others` |
| `/notes/{section}/{slug}` | Markdown 文章页 |
| `/css/site.css`、`/js/site.js` | 站点静态资源 |
| `/favicon.svg`、`/robots.txt` | 站点图标与爬虫规则 |

旧版地址 `/house-price.html`、`/real-house-price.html`、`/login.html`、`/register.html`
由统一 Nginx 入口 301 到 `/cloud/house-price/...`，本应用不再处理。

## 5. 新增笔记

在 `src/main/resources/notes/{section}/` 下新建 `.md` 文件：

```markdown
---
title: SSH 远程登录
date: 2026-08-04
summary: SSH 登录与常用配置
tags: linux,ssh
---

正文 Markdown。
```

- `{slug}` 即文件名去掉 `.md`，也是文章 URL 的最后一段。
- 应用启动时全量扫描并渲染；新增笔记后需要重新构建、发布。
- 板块元数据在 `SiteSections.java` 中维护。
- 站点名称、昵称、邮箱、GitHub、标语和备案号在 `SiteProfile.java` 中维护。

## 6. 本地运行

```bash
# 方式一：直接运行
./mvnw spring-boot:run

# 方式二：打包后运行
./mvnw -B -DskipTests package
java -jar target/cloudfly-site-0.0.1-SNAPSHOT.jar
```

默认监听 `127.0.0.1:8090`，健康检查在 `127.0.0.1:8091/actuator/health`。

可用环境变量：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `SERVER_ADDRESS` | `127.0.0.1` | 监听地址，容器内需 `0.0.0.0` |
| `SERVER_PORT` | `8090` | 应用端口 |
| `MANAGEMENT_PORT` | `8091` | Actuator 端口 |
| `MANAGEMENT_ADDRESS` | `0.0.0.0` | Actuator 监听地址 |
| `FORWARD_HEADERS_STRATEGY` | `none` | 前置可信 Nginx 时为 `native` |

## 7. Docker

```bash
docker compose up -d --build
docker compose ps
docker compose logs -f site
```

- 容器名：`cloudfly-site`
- 宿主机只绑定 `127.0.0.1:8090`
- 内存 384 MB，CPU 0.5
- 健康检查请求容器内 `8091/actuator/health`
- 无数据卷、无外部依赖

## 8. Nginx 统一入口

学习站和房价 Demo 共用仓库根目录的统一入口：

```text
../deploy/nginx/cloudfly.conf
../deploy/nginx/snippets/cloudfly-server-common.conf
../deploy/nginx/snippets/cloudfly-locations.conf
../deploy/setup-nginx-https.sh
```

学习站只需要保证容器在 `127.0.0.1:8090` 可访问；公网域名、TLS 证书、
路径分流（`/`、`/notes/**` → site，`/api/**`、`/cloud/house-price/**` → Demo）
和安装步骤统一由 [../deploy/README.md](../deploy/README.md) 维护，本文不重复。

## 9. 部署

GitHub Actions workflow：

```text
../.github/workflows/deploy-site.yml
```

流程：Maven 构建 → `site/Dockerfile` 镜像 → 推送 ACR → SSH 到 ECS →
在 `SITE_DEPLOY_PATH` 下重建 `site` 容器 → 健康检查。

需要在 GitHub Secrets 中配置：

- 复用 `ACR_REGISTRY`、`ACR_NAMESPACE`、`ACR_USERNAME`、`ACR_PASSWORD`
- 复用 `ECS_HOST`、`ECS_USER`、`ECS_SSH_KEY`、`ECS_HOST_FINGERPRINT`
- 新增 `SITE_DEPLOY_PATH`，例如 `/home/joker/linux-server-learning/site`

## 10. 备案号

页脚统一展示 ICP 备案号：

```text
粤ICP备2026200568号
```

链接指向工信部备案查询：<https://beian.miit.gov.cn/>。

公安联网备案按访问域名分别展示，并带公安备案图标（`static/beian.png`）：

| 域名 | 公安备案号 | 查询链接 code |
| --- | --- | --- |
| `cloudfly-dev.cn` | `粤公网安备44030002021683号` | `44030002021683` |
| `cloudfly-dev.com` | `粤公网安备44030002021684号` | `44030002021684` |

备案号在 `SiteProfile` 中维护：`getIcp()` 返回 ICP 备案号，
`getMpsCode/getMpsNumber/getMpsUrl(host)` 根据请求 Host 返回对应域名的公安备案信息；
`SiteModelAdvice` 注入模板，最终渲染在 `templates/fragments/site.html` 的页脚。
房价 Demo 的静态页面页脚也展示同一备案号，并通过页面脚本 `beian.js` 按域名切换公安备案号。

## 11. 相关文档

- [../houseprice/README.md](../houseprice/README.md)：房价 Demo 入口
- [../ARCHITECTURE.md](../ARCHITECTURE.md)：整体架构与模块说明
- [../houseprice/DEPLOY.md](../houseprice/DEPLOY.md)：房价 Demo 部署
- [../houseprice/CI_CD.md](../houseprice/CI_CD.md)：CI/CD 配置
- [../houseprice/DISTRIBUTED.md](../houseprice/DISTRIBUTED.md)：分布式与负载均衡
- [../deploy/README.md](../deploy/README.md)：统一 Nginx 入口与证书安装
