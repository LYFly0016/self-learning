---
title: 从 ECS 到 Docker + Nginx HTTPS：一次完整的云端部署实践
date: 2026-11-30
summary: 记录房价数据 Demo 从本机 Spring Boot 到 Docker、Nginx、HTTPS、健康检查和资源限制的完整部署过程。
tags: docker,nginx,https,deployment
---

这个项目最初只是本机上的一个 Spring Boot 房价数据 Demo。后来把它搬到了阿里云 ECS，用 Docker Compose 管理应用和 Redis，用 Nginx 终止 TLS，再逐步补上健康检查、资源限制和故障恢复。

这篇文章记录的是最终比较完整的一套部署方式，以及过程中踩到的几个坑。

## 目标架构

```text
公网 443
  -> Nginx (TLS / 反向代理)
  -> 127.0.0.1:8080
  -> Docker: houseprice-app
  -> 阿里云 RDS MySQL / Docker Redis
```

几个关键约束：

- 8080 只绑定 `127.0.0.1`，公网不能直连应用；
- 公网只开放 80 / 443，Nginx 负责跳转和证书；
- Redis 只在 Docker 内网使用，不发布端口；
- 应用和 Redis 都要有健康检查；
- 容器要设置内存 / CPU 限制，避免影响宿主机。

## Docker Compose

应用和 Redis 分别是一个 service：

```yaml
services:
  app:
    build: .
    image: houseprice:latest
    restart: unless-stopped
    mem_limit: 768m
    cpus: 1.0
    ports:
      - "127.0.0.1:8080:8080"
    depends_on:
      redis:
        condition: service_healthy

  redis:
    image: redis:7-alpine
    restart: unless-stopped
    mem_limit: 128m
    cpus: 0.5
    volumes:
      - redis-data:/data
```

Redis 开启了 AOF：

```bash
redis-server --appendonly yes --requirepass "$REDIS_PASSWORD" \
  --maxmemory 96mb --maxmemory-policy allkeys-lru
```

## Nginx 与 HTTPS

Nginx 先监听 80，把 HTTP 请求 301 到 HTTPS；443 上配置证书并反向代理到 `127.0.0.1:8080`。

```nginx
server {
    listen 80 default_server;
    server_name 47.119.118.213 _;

    location / {
        return 301 https://$server_name$request_uri;
    }
}

server {
    listen 443 ssl http2 default_server;
    server_name 47.119.118.213 _;

    ssl_certificate     /etc/ssl/houseprice/fullchain.pem;
    ssl_certificate_key /etc/ssl/houseprice/privkey.pem;

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $remote_addr;
        proxy_set_header X-Forwarded-Proto $scheme;
    }
}
```

两个细节：

- `proxy_set_header X-Forwarded-For $remote_addr;` 是**覆盖**客户端传入的 XFF，而不是追加，否则客户端可以伪造来源 IP；
- 应用侧使用 `server.forward-headers-strategy=native`，让 Tomcat 只信任来自内网代理的转发头。

当前使用自签证书，浏览器会提示不受信任；如果以后有域名，可以直接换成 Let's Encrypt。

## 踩坑一：Docker Hub 太慢

最初的多阶段 Dockerfile 需要拉取 Maven 和 JRE 基础镜像，但服务器访问 Docker Hub 很慢，构建一度卡了半小时。

后来先用本机已有的 JRE 镜像快速构建了一个临时镜像，保证服务上线；正式方案应该是：

- 在 GitHub Actions 等网络更好的环境构建镜像；
- 推送阿里云 ACR；
- ECS 只负责 `docker compose pull && docker compose up -d`。

这也顺带解决了“镜像在服务器本地构建、不可复现”的问题。

## 踩坑二：ufw 和云安全组是两层

安全组放行 443 之后，公网 HTTPS 仍然超时。排查发现服务器本机 ufw 还开着，只放行了 80。

```bash
sudo ufw status verbose
sudo ufw allow 443/tcp
sudo ufw delete allow 8080/tcp
```

云安全组和 ufw 是两层防火墙，只配一层不够。

## 健康检查与故障恢复

应用增加了 Actuator，管理端口只监听容器内 `127.0.0.1:8081`：

```properties
management.server.port=8081
management.server.address=127.0.0.1
management.endpoints.web.exposure.include=health,info
```

Docker healthcheck 直接检查这个接口，它同时覆盖 MySQL 和 Redis：

```yaml
healthcheck:
  test: ["CMD", "curl", "-fsS", "http://127.0.0.1:8081/actuator/health"]
  interval: 30s
  timeout: 5s
  retries: 3
  start_period: 60s
```

故障演练时有一个容易误判的点：

```bash
# 这会被 Docker 视为手动停止，unless-stopped 不会重启
docker kill houseprice-app

# 模拟应用进程崩溃，验证 restart 策略
docker exec houseprice-app sh -c 'kill -TERM 1'
```

另外，Docker 不会因为容器 `unhealthy` 自动重启，需要 autoheal 之类的额外机制。当前实现的是：

- 进程退出 -> 自动重启；
- Redis / MySQL 故障 -> health 变 DOWN；
- 依赖恢复 -> health 自动恢复 UP。

## 资源限制

应用限制 768MB 内存，JVM 使用 75%：

```text
-XX:MaxRAMPercentage=75
-XX:+ExitOnOutOfMemoryError
```

实测堆大小约 576MB。Redis 限制 128MB，`maxmemory` 设为 96MB，给 AOF 和连接留出余量。

## 下一步

后面准备继续补：

- 应用指标和告警；
- Redis / RDS 的异地备份与恢复演练；
- GitHub Actions -> ACR -> ECS 的 CI/CD；
- 域名和正式 TLS 证书。

这套流程跑通之后，云端项目就不只是一个“能访问的 Demo”，而是有网络边界、健康检查、资源限制和恢复路径的完整部署。
