# 监控与告警

## 1. 应用指标

Actuator 管理端口监听在 Docker 内网的 `0.0.0.0:8081`，没有发布到宿主机，
也没有经过 Nginx，因此公网无法访问。

可用端点：

```text
/actuator/health
/actuator/metrics
/actuator/prometheus
```

在宿主机查看某个实例：

```bash
docker exec houseprice-app curl -s http://127.0.0.1:8081/actuator/prometheus | head
```

如果后续部署 Prometheus，可以在 `houseprice-net` 网络中抓取：

```yaml
scrape_configs:
  - job_name: houseprice
    metrics_path: /actuator/prometheus
    static_configs:
      - targets: ["app:8081", "app2:8081", "app3:8081"]
```

## 2. 轻量健康告警

`health-alert.sh` 每分钟检查：

- app / app2 / app3 / redis 容器健康状态；
- 学习站 `cloudfly-site` 容器健康状态（独立 compose 项目）；
- 公网 `https://127.0.0.1/` 是否返回 200（默认落到学习站）；
- 根分区磁盘使用率是否超过阈值（默认 80%）；
- 宿主机内存使用率是否超过阈值（默认 85%）。

状态变化时才发送通知，避免重复刷屏；恢复时也会发一条“已恢复”。

### 配置 webhook

```bash
cd /home/joker/linux-server-learning/houseprice
cp deploy/monitoring/alert.env.example deploy/monitoring/alert.env
chmod 600 deploy/monitoring/alert.env
vim deploy/monitoring/alert.env
```

默认按钉钉自定义机器人格式发送：

```json
{"msgtype":"text","text":{"content":"..."}}
```

如果使用飞书或其他平台，修改 `health-alert.sh` 中的 `payload` 格式即可。

### 手动验证

```bash
cd /home/joker/linux-server-learning/houseprice
./deploy/monitoring/health-alert.sh
```

### 安装 systemd timer（需要 sudo）

```bash
cd /home/joker/linux-server-learning/houseprice
sudo cp deploy/monitoring/health-alert.service \
        deploy/monitoring/health-alert.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now health-alert.timer

systemctl list-timers | grep health
journalctl -u health-alert.service -n 20 --no-pager
```

脚本以 `joker` 用户运行，需要该用户在 `docker` 组中。

## 3. 可选：Prometheus + Grafana

当前先用 Actuator + systemd timer 完成“指标 + 告警”，避免在 Docker Hub 拉取较慢时
引入额外组件。需要图表时，可以在网络条件允许时增加 Prometheus + Grafana：

- Prometheus 抓取 `app:8081`、`app2:8081`、`app3:8081` 的 `/actuator/prometheus`；
- Grafana 配置 Prometheus 数据源；
- 重点看 `http_server_requests_seconds_*`、`jvm_memory_used_bytes`、
  `hikaricp_connections_*`、`up`；
- 告警规则可选：实例 down、5xx 比例、p95 延迟、JVM 堆使用率、连接池等待。
