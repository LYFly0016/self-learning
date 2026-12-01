# Docker 云容器部署说明

## 1. 本次改动

- `server.address` 支持 `SERVER_ADDRESS` 环境变量；Dockerfile 和 compose 中设置为 `0.0.0.0`。
  容器内监听 `127.0.0.1` 时，即使做了端口映射也无法从容器外访问。
- 数据库、Redis 连接信息全部支持环境变量覆盖。
- `Dockerfile` 改为多阶段构建：在镜像内完成 Maven 打包，云上 / CI 构建不再要求宿主机先执行 `mvn package`。
- 新增 `docker-compose.yml`：同时启动应用和 Redis，替代原来 `localhost` 上的 Redis。
- 新增 `.env.example`；真实密码放在 `.env` 中，`.env` 已加入 `.gitignore`。

## 2. 方式一：docker compose（推荐）

前置条件：Docker 20.10+、Docker Compose v2。

```bash
cp .env.example .env
vim .env                 # 填写 DB_URL、DB_USERNAME、DB_PASSWORD、REDIS_PASSWORD

docker compose up -d --build
docker compose ps
docker compose logs -f app
```

> compose 已将应用端口绑定到 `127.0.0.1:8080`，外部无法直连。
> 对外访问请按第 7 节配置 Nginx，然后使用 `https://<公网IP>/`。

常用命令：

```bash
docker compose restart app       # 重启应用
docker compose up -d --build     # 修改代码后重新构建并启动
docker compose down              # 停止容器，保留 Redis 数据卷
docker compose down -v           # 停止并删除 Redis 数据
```

> compose 中的 Redis 是新建的空实例，原有本机 Redis 里的会话不会自动迁移，
> 部署后用户重新登录即可。

如果已有云 Redis，或想复用宿主机上的 Redis：

1. 把 `docker-compose.yml` 中 `app` 的 `REDIS_HOST` 改为实际地址（如云 Redis 内网地址）；
2. 删除或注释掉 `redis` 服务及 `depends_on`；
3. 在 `.env` 中填写对应的 `REDIS_PASSWORD`。

## 3. 方式二：只部署应用容器

如果 Redis / MySQL 已经在云上可用，可以只运行应用容器。

### 3.1 构建并推送镜像

```bash
docker build -t houseprice:latest .

# 以阿里云 ACR 为例
docker tag houseprice:latest registry.cn-hangzhou.aliyuncs.com/<namespace>/houseprice:latest
docker login registry.cn-hangzhou.aliyuncs.com
docker push registry.cn-hangzhou.aliyuncs.com/<namespace>/houseprice:latest
```

### 3.2 在云服务器上运行

```bash
docker run -d --name houseprice \
  --restart unless-stopped \
  -p 8080:8080 \
  -e SERVER_ADDRESS=0.0.0.0 \
  -e DB_URL='jdbc:mysql://<RDS地址>:3306/week3_demo?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai' \
  -e DB_USERNAME='dev' \
  -e DB_PASSWORD='<数据库密码>' \
  -e REDIS_HOST='<Redis地址>' \
  -e REDIS_PORT=6379 \
  -e REDIS_PASSWORD='<Redis密码>' \
  houseprice:latest
```

如果 Redis 运行在宿主机上（Linux）：

```bash
docker run -d --name houseprice \
  --add-host=host.docker.internal:host-gateway \
  ...
  -e REDIS_HOST=host.docker.internal \
  ...
  houseprice:latest
```

也可以直接使用宿主机的 Redis 容器名 / 云 Redis 内网地址。

## 4. 环境变量

| 变量 | 必填 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `SERVER_ADDRESS` | 容器中必填 | `127.0.0.1` | 容器中必须为 `0.0.0.0` |
| `SERVER_PORT` | 否 | `8080` | 应用监听端口 |
| `DB_URL` | 否 | 项目内 RDS 地址 | JDBC 连接串 |
| `DB_USERNAME` | 否 | `dev` | 数据库用户名 |
| `DB_PASSWORD` | **是** | 无 | 数据库密码 |
| `REDIS_HOST` | 否 | `localhost` | Redis 地址；compose 中为 `redis` |
| `REDIS_PORT` | 否 | `6379` | Redis 端口 |
| `REDIS_PASSWORD` | **是** | 无 | Redis 密码 |
| `JPA_SHOW_SQL` | 否 | `true` | 生产建议 `false` |
| `APP_PORT` | 否 | `8080` | compose 映射到宿主机的端口 |
| `MANAGEMENT_PORT` | 否 | `8081` | Actuator 管理端口，仅容器内回环，不对外发布 |
| `FORWARD_HEADERS_STRATEGY` | 否 | `none` | 直接暴露时必须为 `none`；前置可信 Nginx 后改 `native` |

## 5. 上云检查清单

- [ ] 云服务器安全组只放行 `80`、`443`；不要对公网放行 `8080`（应用只监听 `127.0.0.1`）。
- [ ] 云服务器本机防火墙也要放行 `80`、`443`：
      `sudo ufw allow 80/tcp`、`sudo ufw allow 443/tcp`。
      阿里云安全组和 ufw 是两层防火墙，只开一层公网仍然会连接超时。
- [ ] 阿里云 RDS 白名单加入云服务器的公网 / VPC 出口 IP，否则会连接超时。
- [ ] Redis 若不在 compose 网络内，确认地址、密码、防火墙 / 安全组，以及 `bind` / `protected-mode` 配置。
- [ ] 密码通过环境变量或平台密钥管理注入，不要写进 Dockerfile 或提交到 Git。
- [ ] 生产环境建议前置 Nginx 并配置 HTTPS。应用默认 `FORWARD_HEADERS_STRATEGY=none`，
      不会信任客户端伪造的 `X-Forwarded-For`；接入可信 Nginx 后改为 `native`，并：
      - 只把应用端口绑定到 `127.0.0.1` 或私有网络，安全组不直接放行 8080；
      - Nginx 使用 `proxy_set_header X-Forwarded-For $remote_addr;` 覆盖客户端传入值；
      - 传递 `X-Forwarded-Proto $scheme`，登录 Cookie 才会带 `Secure`。
- [ ] 容器时区已设置为 `Asia/Shanghai`，JVM 也会使用东八区。

## 6. 常见问题

**应用启动失败，提示无法连接 MySQL**
检查 RDS 白名单、`DB_URL` 地址和端口、账号密码。可在云服务器上先用 `telnet <RDS地址> 3306` 测试连通性。

**Redis 连接被拒绝**
单容器部署时 `localhost` 指的是容器自身。把 `REDIS_HOST` 改为 Redis 容器名、宿主机地址或云 Redis 地址。

**公网 IP:8080 无法访问**
这是预期行为：应用只监听 `127.0.0.1:8080`，外部必须经过 Nginx。请使用 `https://<公网IP>/`，并确认安全组放行 80/443。

**安全组已放行 443，但公网 HTTPS 仍然超时**
检查本机 ufw：`sudo ufw status verbose`，执行 `sudo ufw allow 443/tcp`。
安全组和 ufw 是两层防火墙，只放行其中一层不够。

**Docker 拉取基础镜像 / Maven 下载依赖很慢**
给 Docker 配置镜像加速器；Maven 可在构建机配置阿里云 Maven 镜像后重新构建。

## 7. Nginx + HTTPS

应用配置为 `FORWARD_HEADERS_STRATEGY=native`，只监听 `127.0.0.1:8080`；
Nginx 终止 TLS 并覆盖 `X-Forwarded-For`，应用限流使用真实客户端 IP。

仓库内已提供：

- `deploy/nginx/houseprice.conf`：80 跳转 443，443 反向代理到应用；
- `deploy/setup-nginx-https.sh`：生成自签证书、安装配置并重载 Nginx。

执行：

```bash
cd /home/joker/linux-server-learning/houseprice
sudo bash deploy/setup-nginx-https.sh
```

然后：

1. 阿里云安全组放行 `80`、`443`，关闭 `8080` 公网入方向；
2. 访问 `https://47.119.118.213/`；
3. 浏览器会提示自签证书不受信任，手动信任或使用 `curl -k` 测试。

验证：

```bash
curl -kI https://47.119.118.213/
curl -k https://47.119.118.213/api/house-prices
curl -I http://47.119.118.213/          # 应返回 301
```

后续有域名时，把域名 A 记录解析到该公网 IP，然后使用 Certbot 申请 Let's Encrypt 证书：

```bash
sudo certbot --nginx -d your.domain.com
```

并将 `deploy/nginx/houseprice.conf` 中 `server_name` 与证书路径同步更新。

## 8. 真实房价数据（国家统计局）

页面：

- 真实数据：`https://<公网IP>/real-house-price.html`（需登录）
- 测试数据：`https://<公网IP>/house-price.html`（保留，接口仍为 `/api/house-prices`）

真实数据接口：

```text
GET /api/house-prices/real?city=重庆    # city 可选，支持城市名称或城市编码
```

- 数据来源：国家统计局「70 个大中城市商品住宅销售价格变动情况」。
- 指标：新建商品住宅、二手住宅销售价格指数；
  环比为“上月=100”，同比为“上年同月=100”。高于 100 表示上涨，低于 100 表示下跌。
- 注意：这是价格指数，不是具体房源成交价或每平方米均价。
- 应用内存缓存 6 小时；首次请求约 2-3 秒，之后走缓存。
- 统计局通常月中发布上月数据，应用会自动向前回溯最多 3 个月，取有值的最新月份。
- 上游不可用时返回统一 502 `UPSTREAM_ERROR`；如果已有旧缓存，会降级返回旧数据。

可配置项（`application.properties`，也可用同名环境变量覆盖）：

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `houseprice.nbs.base-url` | `https://data.stats.gov.cn` | 统计局站点地址 |
| `houseprice.nbs.dataset-id` | `3eb43764...` | 70 城住宅销售价格指数数据集 |
| `houseprice.nbs.root-id` | `fc982599...` | 数据根节点 |
| `houseprice.nbs.city-catalog-id` | `44016f1b...` | 70 城地区目录 |
| `houseprice.nbs.new-home-mom-id` | `732f9cca...` | 新建商品住宅环比指标 |
| `houseprice.nbs.new-home-yoy-id` | `fb430463...` | 新建商品住宅同比指标 |
| `houseprice.nbs.second-hand-mom-id` | `05dd255e...` | 二手住宅环比指标 |
| `houseprice.nbs.second-hand-yoy-id` | `11ad0996...` | 二手住宅同比指标 |
| `houseprice.nbs.cache-minutes` | `360` | 缓存分钟数 |
| `houseprice.nbs.connect-timeout-seconds` | `5` | 连接统计局超时 |
| `houseprice.nbs.read-timeout-seconds` | `20` | 读取统计局超时 |

该接口是统计局站点内部的 AJAX 接口，没有官方文档；如果站点改版，
需要重新获取数据集、根节点和指标 ID 并更新上述配置。原测试数据接口
`/api/house-prices` 与真实接口完全独立，可继续用于本地测试和对比。

## 9. 健康检查、故障恢复与资源限制

### 健康检查

应用已引入 Actuator，管理端口只监听容器内回环 `127.0.0.1:8081`，不通过 Nginx 或宿主机端口对外暴露。

- 健康接口同时检查 MySQL 和 Redis。
- Compose 每 30 秒检查一次，连续 3 次失败标记为 unhealthy。
- 查看方式：

```bash
docker compose ps
docker inspect -f '{{.State.Health.Status}}' houseprice-app
docker exec houseprice-app curl -s http://127.0.0.1:8081/actuator/health
```

正常返回：

```json
{"status":"UP"}
```

Redis 停止时会快速返回 503（已配置 2 秒 Redis 超时）：

```json
{"status":"DOWN"}
```

> Docker 不会因为容器 unhealthy 自动重启；`restart: unless-stopped` 只处理进程退出。
> 如果需要对 unhealthy 自动拉起，可增加 autoheal 容器或 systemd timer。

### 故障恢复演练

```bash
# 1. 模拟应用进程崩溃：容器内终止 Java 进程
docker exec houseprice-app sh -c 'kill -TERM 1'
docker inspect -f '{{.RestartCount}} {{.State.Status}}' houseprice-app
# 预期 RestartCount 增加，容器自动恢复 running

# 2. 模拟 Redis 故障
docker compose stop redis
docker exec houseprice-app curl -s -o /dev/null -w '%{http_code}\n' \
  http://127.0.0.1:8081/actuator/health   # 预期 503
docker compose start redis
docker exec houseprice-app curl -s http://127.0.0.1:8081/actuator/health  # 恢复 UP
```

注意：`docker kill houseprice-app` 会被视为手动停止，`unless-stopped` 不会自动重启；
模拟进程崩溃请使用容器内的 `kill -TERM 1`。

Redis AOF 持久化已验证：停止/启动 Redis 后，测试 key 仍然存在。

### 资源限制

| 服务 | 内存 | CPU | JVM / Redis 配置 |
| --- | --- | --- | --- |
| app | `768m` | `1.0` | `-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError`，堆约 576m |
| redis | `128m` | `0.5` | `maxmemory 96mb`，`allkeys-lru` |

查看实际生效值：

```bash
docker stats --no-stream
docker inspect houseprice-app | jq '.[0].HostConfig | {Memory, NanoCpus}'
docker exec houseprice-app java -XX:+PrintFlagsFinal -version 2>/dev/null \
  | grep -E 'MaxHeapSize|MaxRAMPercentage'
docker exec houseprice-redis redis-cli INFO memory | grep maxmemory
```

修改 `docker-compose.yml` 中的限制后执行：

```bash
docker compose up -d --no-build
```

如果出现 OOM，JVM 会因 `ExitOnOutOfMemoryError` 退出，`restart: unless-stopped`
会自动拉起；同时应结合监控告警排查内存是否设置过小。

## 10. 个人学习站与 Markdown 笔记

站点根路径现在是个人学习站 **Cloudfly学习总结**，云端 Demo 已移到
`/cloud/house-price/` 下。

页面结构：

| 路径 | 内容 |
| --- | --- |
| `/` | 首页：学习方向、最近笔记、云端项目、关于 |
| `/notes/android` | 安卓 Framework 学习板块 |
| `/notes/ai` | AI 学习板块 |
| `/notes/cloud` | 云端开发板块 |
| `/notes/others` | 其他学习与工具 |
| `/notes/{section}/{slug}` | Markdown 文章页 |
| `/cloud/house-price/` | 房价数据 Demo |
| `/cloud/house-price/real-house-price.html` | 真实房价指数页面 |

旧地址 `/house-price.html`、`/real-house-price.html`、`/login.html`、`/register.html`
会 302 到新路径，避免旧书签失效。

### 新增一篇笔记

在 `src/main/resources/notes/{section}/{slug}.md` 新建文件，`section` 只能是
`android` / `ai` / `cloud` / `others`：

```markdown
---
title: 文章标题
date: 2026-12-01
summary: 一句话摘要
tags: android,framework
---

正文 Markdown。
```

- `{slug}` 就是文章 URL 的最后一段，建议只使用字母、数字、短横线和下划线；
- 应用启动时扫描 Markdown，渲染为 HTML，并按日期倒序展示；
- 首页“最近更新”自动取最新 4 篇；
- 新增文章后需要重新打包并部署应用；
- 板块名称、描述和学习方向在 `SiteSections.java` 中维护。

### 重新发布

```bash
cd /home/joker/linux-server-learning/houseprice
bash ./mvnw -B -DskipTests package

# 当前服务器使用了本地基础镜像的临时构建方式
cp target/houseprice-0.0.1-SNAPSHOT.jar /tmp/hp-image-build/app.jar
docker build -t houseprice:latest /tmp/hp-image-build
docker compose up -d --no-build --force-recreate app
```

接入 CI/CD 后，可以改成在 GitHub Actions 构建并推送到 ACR，ECS 只负责拉取镜像。

### 简历使用提示

当前站点通过 `https://47.119.118.213/` + 自签证书访问，浏览器会提示证书不受信任。
正式写进简历前，建议购买域名并解析到该 EIP，再用 Let's Encrypt 申请正式证书；
Nginx 的 `server_name`、证书路径和页面中的站点信息同步更新即可。
