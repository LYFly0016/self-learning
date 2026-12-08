# 分布式与负载均衡改造

这次改造把原先单实例的 Spring Boot 应用，调整为：

```text
客户端
  -> Nginx :443 (least_conn 负载均衡)
  -> app1 :8080 / app2 :8081 / app3 :8082
  -> Redis（共享 Session / 限流）
  -> RDS MySQL（共享业务数据）
```

> 2026-12-08 拆分后，学习站 `/`、`/notes/**` 由独立的 `site` 应用
> （`127.0.0.1:8090`）提供；本文件描述的 `least_conn` 三实例只负责
> `/api/**` 与 `/cloud/house-price/**`。压测时两类路径的统计口径需要分开看。

## 1. 为什么可以水平扩展

应用本身是无状态的：

- 登录 Session 存在 Redis，而不是 JVM 内存；
- 注册 / 登录限流计数存在 Redis，多个实例共享；
- 文件、上传等本地状态没有；
- 业务数据在 RDS MySQL；
- 静态页面与资源打包在镜像中，每个实例完全一致。

因此不需要 Nginx 做 sticky session：任何实例都能校验同一个
`SESSION_ID`，并读取同一份限流计数。

需要注意：国家统计局真实房价数据目前是**每个实例各自做内存缓存**。
3 个实例冷启动时最多各请求一次统计局接口，之后各自命中本地缓存。
这是当前设计的一个取舍，后续可以改成 Redis 共享缓存。

## 2. Compose 三实例

[docker-compose.yml](docker-compose.yml) 中 `app`、`app2`、`app3` 复用同一镜像和环境配置：

| 服务 | 宿主机端口 | INSTANCE_ID |
| --- | --- | --- |
| `app` | `127.0.0.1:8080` | `app1` |
| `app2` | `127.0.0.1:8081` | `app2` |
| `app3` | `127.0.0.1:8082` | `app3` |

- 三个实例都只绑定回环地址，公网仍然只能经过 Nginx；
- 每个实例内存限制 768MB、CPU 1.0；
- 每个实例数据库连接池上限 5，三个实例合计约 15 个连接；
- Redis 仍然只有一个实例，Session 和限流共享。

应用通过 `InstanceIdFilter` 给所有响应加上：

```text
X-Instance: app1 / app2 / app3
```

这个头用于验证负载均衡分布和排查请求落到了哪个实例。

## 3. Nginx 负载均衡

统一入口 [`../deploy/nginx/cloudfly.conf`](../deploy/nginx/cloudfly.conf) 中的 upstream：

```nginx
upstream houseprice_backend {
    least_conn;
    server 127.0.0.1:8080 max_fails=3 fail_timeout=10s;
    server 127.0.0.1:8081 max_fails=3 fail_timeout=10s;
    server 127.0.0.1:8082 max_fails=3 fail_timeout=10s;
    keepalive 32;
}
```

关键点：

- `least_conn`：优先转发给当前连接数最少的实例；
- `max_fails` / `fail_timeout`：实例连续失败 3 次后临时摘除；
- `proxy_next_upstream`：连接失败、超时或 5xx 时自动尝试下一个实例；
- `keepalive 32` + `Connection ""`：复用上游连接，减少握手开销；
- `X-Forwarded-For` 仍然由 Nginx 覆盖，应用设置
  `FORWARD_HEADERS_STRATEGY=native`，限流使用真实客户端 IP。

生产配置已通过脚本应用到 443 入口，公网请求已验证会分发到
app1/app2/app3。后续修改 upstream 后仍可重新执行：

```bash
cd /home/joker/linux-server-learning
sudo bash deploy/setup-nginx-https.sh
```

脚本会重新安装 `cloudfly.conf` 与 snippets、执行 `nginx -t` 并 reload。

## 4. 压测脚本

新增 [scripts/load_test.py](scripts/load_test.py)，只依赖 Python 标准库：

```bash
python3 scripts/load_test.py \
  --base http://127.0.0.1:8088 \
  --requests 600 \
  --concurrency 60
```

脚本流程：

1. 登录固定测试用户 `loadtest_demo`，不存在则注册；
2. 通过 8080/8081/8082 直接预热每个实例的真实房价缓存；
3. 通过负载均衡入口并发请求 Demo 路径：
   - `/cloud/house-price/index.html` 静态首页
   - `/api/house-prices/real` 真实房价接口（Redis Session + 本地缓存）
   - `/api/auth/me` 用户信息（Redis Session + MySQL）
4. 输出吞吐、状态码、p50/p95/p99 延迟和 `X-Instance` 分布。

学习站的 `/` 和 `/notes/**` 已由 `site` 应用提供，不再计入 Demo 的
`X-Instance` 分布。

### 本次测试结果

> 以下数据在 2026-12-08 拆分前测得。当时 `/` 与 `/notes/cloud` 仍由 Demo
> 渲染，现在这两个路径已分流到 `site`，复测时应以 Demo 路径为准。

测试时使用了一个临时的非 root Nginx（`127.0.0.1:8088`，HTTP）作为负载均衡入口，
upstream 配置与生产 443 入口一致。这样可以在不执行 sudo 的情况下验证
“3 个实例 + least_conn + 共享 Session” 的行为。

**正常负载：600 请求 / 60 并发**

```text
duration      : 4.11s
throughput    : 146.13 req/s
success rate  : 600/600 (100.0%)
status codes  : {200: 600}
latency (ms)  : p50=350.9 p95=1055.6 p99=1485.7 max=1632.5
X-Instance    : {'app1': 189, 'app2': 212, 'app3': 199}
```

**故障演练：停掉 app2，300 请求 / 30 并发**

```text
duration      : 1.51s
throughput    : 199.25 req/s
success rate  : 300/300 (100.0%)
status codes  : {200: 300}
latency (ms)  : p50=138.1 p95=236.9 p99=269.8 max=314.6
X-Instance    : {'app1': 152, 'app3': 148}
```

结论：

- 三个实例分布基本均匀（189 / 212 / 199）；
- app2 停止后没有请求失败，Nginx 自动把流量切到 app1/app3；
- app2 恢复后重新加入 upstream，再次出现 `X-Instance: app2`；
- 60 并发时延迟明显高于 30 并发，说明当前宿主机的 CPU 是主要瓶颈；
  在**同一台 ECS** 上增加 JVM 实例不会增加总 CPU，只是分摊连接和隔离进程。
  真正的横向扩容需要多台 ECS / 容器节点 + 云负载均衡。

## 5. 当前局限与下一步

这次改造解决的是“应用层无状态 + 多实例 + Nginx 负载均衡”，但还没有做到完整的高可用：

| 组件 | 当前状态 | 下一步 |
| --- | --- | --- |
| Nginx | 生产 upstream 已应用；单台宿主机进程 | 阿里云 CLB/SLB，或 keepalived + 多台 Nginx |
| Redis | 单容器；已支持 `REDIS_SSL`；已加备份脚本 | 云 Redis 主从/集群；Session 和限流是共享状态 |
| MySQL | RDS 单实例 | 确认 RDS 高可用/备份策略，做恢复演练 |
| NBS 数据缓存 | 每实例内存缓存 | 可改为 Redis 共享缓存，减少重复上游请求 |
| 应用监控 | Actuator health + Prometheus 指标 + health-alert 定时脚本 | 可选 Prometheus/Grafana 图表和告警面板 |
| CI/CD | GitHub Actions workflow 已加入 | 配置 ACR/ECS Secrets 后启用 |
| 压测 | 单机脚本 | 多机压测、逐步加压、观察 CPU/连接池/Redis |

压测用户 `loadtest_demo`、对应的 Session 和限流 key 在测试后已清理。
后续重复压测时，脚本会重新注册该用户，测试完成后按需删除。

## 6. 监控、CI/CD 与备份

### 监控告警

- 应用已暴露 Actuator 指标：
  `/actuator/health`、`/actuator/metrics`、`/actuator/prometheus`；
- 管理端口 8081 只在 Docker 内网监听，不发布到宿主机，也不经过 Nginx；
- [deploy/monitoring/health-alert.sh](deploy/monitoring/health-alert.sh)
  每分钟检查容器健康、公网 HTTPS、磁盘和内存，状态变化时发送 webhook；
- 安装说明见 [deploy/monitoring/README.md](deploy/monitoring/README.md)。

### CI/CD

- workflow：`.github/workflows/deploy.yml`；
- 流程：Maven 编译 -> 构建仓库 Dockerfile -> 推送阿里云 ACR ->
  SSH 到 ECS -> 滚动重建 app/app2/app3 -> 公网健康检查；
- 配置步骤和 Secrets 见 [CI_CD.md](CI_CD.md)；
- 使用 GitHub 托管 runner 时需要允许其 SSH 到 ECS，或改用 self-hosted runner。

### Redis 备份 / 云 Redis

- 手动或定时备份：`scripts/redis_backup.sh`，默认保留最近 14 份；
- 恢复演练和 RDS 恢复步骤见 [deploy/backup/README.md](deploy/backup/README.md)；
- 当前 Redis 仍是单容器，只能防进程故障，不能防整台 ECS 故障；
  生产建议切换阿里云 Redis，多可用区部署，并在 `.env` 设置
  `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`、`REDIS_SSL=true`。
