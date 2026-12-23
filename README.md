# Linux Server Learning

个人学习站与云端实践项目记录

## 项目结构

| 目录 | 说明 |
| --- | --- |
| `site/` | 个人学习站「Cloudfly学习总结」，独立 Spring Boot 应用，端口 8090 |
| `houseprice/` | 房价数据 Demo，Spring Boot + MySQL + Redis，三实例部署 |
| `deploy/` | 两个应用共用的 Nginx 统一入口与安装脚本 |

学习站和房价 Demo 通过同一个 Nginx 入口按路径分流：

```text
/、/notes/**、站点静态资源        -> site:8090
/api/、/cloud/house-price/、Swagger -> houseprice:8080-8082
```

站点页脚展示备案号：`粤ICP备2026200568号`。公安联网备案按域名区分：

- `cloudfly-dev.cn`：`粤公网安备44030002021683号`
- `cloudfly-dev.com`：`粤公网安备44030002021684号`

访问域名：

- <https://cloudfly-dev.cn/>
- <https://cloudfly-dev.com/>

两个域名解析到同一台 ECS，由 Nginx SNI 分别使用各自的证书。

## 文档索引

| 文档 | 内容 |
| --- | --- |
| [site/README.md](site/README.md) | 学习站定位、路由、笔记与独立发布 |
| [houseprice/README.md](houseprice/README.md) | 房价 Demo 功能、接口、本地运行 |
| [ARCHITECTURE.md](ARCHITECTURE.md) | 两个应用的总体架构与模块详解 |
| [houseprice/DEPLOY.md](houseprice/DEPLOY.md) | 房价 Demo 部署与上云 |
| [houseprice/DISTRIBUTED.md](houseprice/DISTRIBUTED.md) | 三实例、负载均衡、压测 |
| [houseprice/CI_CD.md](houseprice/CI_CD.md) | GitHub Actions 发布流程 |
| [deploy/README.md](deploy/README.md) | 统一 Nginx 入口、域名证书与分流 |

> `deploy/README.md` 是统一 Nginx 入口、域名和证书的唯一安装说明；
> `site/README.md` 与 `houseprice/README.md` 只保留各自项目的开发/发布说明。

## 快速启动

```bash
# 学习站
cd site && docker compose up -d --build

# 房价 Demo（先准备 .env）
cd ../houseprice && cp .env.example .env && docker compose up -d --build

# 统一 Nginx 入口
cd .. && sudo bash deploy/setup-nginx-https.sh
```

## Linux Basic

- SSH远程登录 
- Linux文件操作 
- 进程管理 
- 网络端口 
- 防火墙 
- crontab 
- 日志排查

## Alibaba Cloud

- Alibaba Cloud ECS 云服务器创建与配置
- Ubuntu 24.04 环境搭建
- 安全组配置
- SSH 远程连接
- RDS MySQL 云数据库创建与连接
- OSS 对象存储 Bucket 创建
- ECS 访问 OSS
- RAM 用户、角色与权限配置

## MySQL & Redis

- MySQL 数据库创建与管理
- 数据表设计与 SQL 操作
- Spring Boot 集成 MySQL
- Spring Data JPA 数据访问
- Redis 安装与配置
- Redis 密码认证
- Spring Boot 集成 Redis
- Redis Session 会话管理

## Spring Boot Backend

- Spring Boot 项目搭建
- Maven 依赖管理
- 用户注册与登录
- BCrypt 密码加密
- Redis Session 身份认证
- 登录状态校验与退出
- MySQL 房价数据管理
- 前端 HTML / CSS / JavaScript
- Fetch API 前后端交互
- Nginx 反向代理
- systemd 服务管理
- ECS 项目部署
- 环境变量与敏感配置管理
- Git 版本管理

## 环境：
- Alibaba Cloud ECS
- Ubuntu 24.04
- Docker
- Git
