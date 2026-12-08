# Docker 云容器部署说明

> **2026-12-08 拆分说明**：个人学习站已从 `houseprice` 拆分为独立项目
> [`../site/`](../site/README.md)，默认监听 `127.0.0.1:8090`，不依赖 MySQL/Redis。
> 本文档主要描述房价 Demo 的部署；统一 Nginx 入口见
> [`../deploy/nginx/cloudfly.conf`](../deploy/nginx/cloudfly.conf)，
> 安装脚本为 [`../deploy/setup-nginx-https.sh`](../deploy/setup-nginx-https.sh)。

## 1. 部署方式概览

| 方式 | 适用场景 | 入口 |
| --- | --- | --- |
| Docker Compose | 推荐；一次启动 `app` / `app2` / `app3` 与 Redis | 第 2 节 |
| 只运行应用容器 | MySQL / Redis 已在云上可用 | 第 3 节 |

两种方式都只把应用发布到 `127.0.0.1`，公网流量必须经过统一 Nginx。
镜像由 `houseprice/Dockerfile` 多阶段构建，数据库与 Redis 连接全部支持
环境变量覆盖；真实密码放在 `.env` 中，`.env` 已被 `.gitignore` 忽略。

## 2. 方式一：docker compose（推荐）

前置条件：Docker 20.10+、Docker Compose v2。

```bash
cp .env.example .env
vim .env                 # 填写 DB_URL、DB_USERNAME、DB_PASSWORD、REDIS_PASSWORD

docker compose up -d --build
docker compose ps
docker compose logs -f app
```

> compose 将三个实例绑定到 `127.0.0.1:8080-8082`，外部无法直连。
> 对外访问请按第 7 节配置 Nginx，然后使用
> `https://<域名>/cloud/house-price/`。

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
  -e DB_URL='jdbc:mysql://<RDS地址>:3306/cloud_demo?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai' \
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
| `DB_POOL_SIZE` | 否 | `5` | 每个应用的 Hikari 连接池上限 |
| `REDIS_HOST` | 否 | compose `redis`；本地 `localhost` | Redis 地址；可改为云 Redis 内网地址 |
| `REDIS_PORT` | 否 | `6379` | Redis 端口 |
| `REDIS_PASSWORD` | **是** | 无 | Redis 密码 |
| `REDIS_SSL` | 否 | `false` | 云 Redis 使用 TLS 时设为 `true` |
| `JPA_SHOW_SQL` | 否 | `true` | 生产建议 `false` |
| `APP_PORT` | 否 | `8080` | compose 映射到宿主机的端口 |
| `MANAGEMENT_PORT` | 否 | `8081` | Actuator 管理端口，仅容器内回环，不对外发布 |
| `FORWARD_HEADERS_STRATEGY` | 否 | `none` | 直接暴露时必须为 `none`；前置可信 Nginx 后改 `native` |

## 5. 上云检查清单

- [ ] 云服务器安全组只放行 `80`、`443`；不要对公网放行 `8080-8082`、`8090`
      （两个应用只监听 `127.0.0.1`）。
- [ ] 云服务器本机防火墙也要放行 `80`、`443`：
      `sudo ufw allow 80/tcp`、`sudo ufw allow 443/tcp`。
      阿里云安全组和 ufw 是两层防火墙，只开一层公网仍然会连接超时。
- [ ] 阿里云 RDS 白名单加入云服务器的公网 / VPC 出口 IP，否则会连接超时。
- [ ] Redis 若不在 compose 网络内，确认地址、密码、防火墙 / 安全组，以及 `bind` / `protected-mode` 配置。
- [ ] 密码通过环境变量或平台密钥管理注入，不要写进 Dockerfile 或提交到 Git。
- [ ] 生产环境建议前置 Nginx 并配置 HTTPS。应用默认 `FORWARD_HEADERS_STRATEGY=none`，
      不会信任客户端伪造的 `X-Forwarded-For`；接入可信 Nginx 后改为 `native`，并：
      - 只把应用端口绑定到 `127.0.0.1` 或私有网络，安全组不直接放行应用端口；
      - Nginx 使用 `proxy_set_header X-Forwarded-For $remote_addr;` 覆盖客户端传入值；
      - 传递 `X-Forwarded-Proto $scheme`，登录 Cookie 才会带 `Secure`。
- [ ] 容器时区已设置为 `Asia/Shanghai`，JVM 也会使用东八区。

## 6. 常见问题

**应用启动失败，提示无法连接 MySQL**
检查 RDS 白名单、`DB_URL` 地址和端口、账号密码。可在云服务器上先用 `telnet <RDS地址> 3306` 测试连通性。

**Redis 连接被拒绝**
单容器部署时 `localhost` 指的是容器自身。把 `REDIS_HOST` 改为 Redis 容器名、宿主机地址或云 Redis 地址。

**公网 IP:8080 无法访问**
这是预期行为：应用只监听 `127.0.0.1:8080`，外部必须经过 Nginx。请使用
`https://<域名>/cloud/house-price/`，并确认安全组放行 80/443。

**安全组已放行 443，但公网 HTTPS 仍然超时**
检查本机 ufw：`sudo ufw status verbose`，执行 `sudo ufw allow 443/tcp`。
安全组和 ufw 是两层防火墙，只放行其中一层不够。

**Docker 拉取基础镜像 / Maven 下载依赖很慢**
给 Docker 配置镜像加速器；Maven 可在构建机配置阿里云 Maven 镜像后重新构建。

## 7. Nginx + HTTPS

应用只监听 `127.0.0.1:8080-8082`；前置统一 Nginx 时在 `.env` 设置
`FORWARD_HEADERS_STRATEGY=native`。Nginx 终止 TLS 并覆盖 `X-Forwarded-For`，
应用限流使用真实客户端 IP。

拆分后推荐使用仓库根目录的统一入口：

- `deploy/nginx/cloudfly.conf`：80 跳转 443，按路径分发到学习站和房价 Demo；
- `deploy/nginx/snippets/`：公共路径分流与 server 配置；
- `deploy/setup-nginx-https.sh`：检查域名证书、安装统一配置并重载 Nginx。

当前已接入两个域名，各自使用独立的 Nginx 证书：

| 域名 | 证书目录 |
| --- | --- |
| `cloudfly-dev.cn`、`www.cloudfly-dev.cn` | `/etc/ssl/cloudfly/cloudfly-dev.cn/` |
| `cloudfly-dev.com`、`www.cloudfly-dev.com` | `/etc/ssl/cloudfly/cloudfly-dev.com/` |
| `47.119.118.213` | `/etc/ssl/cloudfly/`（自签，default_server 回退） |

证书安装、DNS、验证和续期步骤见
[`deploy/README.md`](../deploy/README.md)。

安装配置：

```bash
cd /home/joker/linux-server-learning
sudo bash deploy/setup-nginx-https.sh
```

Demo 不再维护独立的 Nginx 配置，统一入口是唯一配置来源；旧的
`sites-enabled/houseprice*` 会由安装脚本移出，避免 `default_server` 冲突。

验证：

```bash
for host in cloudfly-dev.cn cloudfly-dev.com; do
  curl -sI "https://$host/" | head -1
  curl -s "https://$host/" | grep -o '粤ICP备2026200568号'
done
curl -sI https://cloudfly-dev.cn/cloud/house-price/index.html | head -1
curl -kI https://47.119.118.213/        # IP 回退，自签证书
```

## 8. 真实房价数据（国家统计局）

页面：

- 真实数据：`https://<域名>/cloud/house-price/real-house-price.html`（需登录）
- 测试数据：`https://<域名>/cloud/house-price/house-price.html`（接口 `/api/house-prices`）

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

## 10. 分布式与负载均衡

当前部署已扩展为 3 个应用实例（`app` / `app2` / `app3`），共享 Redis 和 RDS，
由 Nginx `least_conn` 做负载均衡；应用无状态，Session 和限流都在 Redis 中。

完整设计、故障演练和压测结果见 [DISTRIBUTED.md](DISTRIBUTED.md)。

统一 Nginx upstream 配置见仓库根目录 `deploy/nginx/cloudfly.conf`，
安装或更新：

```bash
cd /home/joker/linux-server-learning
sudo bash deploy/setup-nginx-https.sh
```

压测：

```bash
python3 scripts/load_test.py --base https://127.0.0.1 \
  --requests 600 --concurrency 60
```

## 11. 监控、CI/CD 与备份

- **应用指标**：Actuator 管理端口 8081 只在 Docker 内网监听，
  提供 `/actuator/health`、`/actuator/metrics`、`/actuator/prometheus`；
- **轻量告警**：
  [deploy/monitoring/health-alert.sh](deploy/monitoring/health-alert.sh)
  检查容器健康、公网 HTTPS、磁盘和内存，状态变化时发送钉钉/自定义 webhook；
  安装 systemd timer 的步骤见
  [deploy/monitoring/README.md](deploy/monitoring/README.md)；
- **CI/CD**：GitHub Actions workflow 位于仓库根目录
  `.github/workflows/deploy.yml`，流程为 Maven 编译 -> 构建 Dockerfile ->
  推送 ACR -> SSH 到 ECS 滚动重建三实例；配置说明见 [CI_CD.md](CI_CD.md)；
- **Redis 备份/恢复**：`scripts/redis_backup.sh` 备份 RDB，
  默认保留 14 份，可上传 OSS；恢复演练和 RDS 恢复步骤见
  [deploy/backup/README.md](deploy/backup/README.md)；
- **云 Redis**：生产建议使用阿里云 Redis 多可用区实例，在 `.env` 设置
  `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`、`REDIS_SSL=true`；
  本机单容器 Redis 只适合演示。
