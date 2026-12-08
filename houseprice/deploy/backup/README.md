# Redis 备份与恢复

当前 Redis 使用 AOF + 命名卷，容器重启/重建后数据仍在。
但数据卷和 ECS 在同一块盘上，不能替代异地备份。

## 1. 手动备份

```bash
cd /home/joker/linux-server-learning/houseprice
./scripts/redis_backup.sh
```

默认：

- 备份目录：`~/redis-backups`
- 保留：最近 14 份
- 文件名：`redis-YYYYMMDD-HHMMSS.rdb`

可选环境变量：

```bash
REDIS_BACKUP_DIR=/data/backups \
REDIS_BACKUP_RETENTION=30 \
OSS_BUCKET=my-private-bucket \
OSS_PREFIX=cloudfly/redis \
./scripts/redis_backup.sh
```

`OSS_BUCKET` 设置且本机安装了 `ossutil` 时，会额外上传到 OSS。
备份包含会话和限流 key，建议使用私有 Bucket，并限制访问权限。

## 2. 定时备份

用当前用户的 crontab：

```bash
crontab -e
```

```cron
0 3 * * * cd /home/joker/linux-server-learning/houseprice && ./scripts/redis_backup.sh >> /tmp/redis-backup.log 2>&1
```

如果你的站点更依赖 Redis（例如缓存了重要数据），可以把频率提高到每小时。

## 3. 恢复演练

恢复会清空当前 Redis 数据，导致用户重新登录，请在维护窗口执行。

```bash
cd /home/joker/linux-server-learning/houseprice

# 1. 停止 Redis
docker compose stop redis

# 2. 清空当前数据卷（注意：会删除当前 Redis 数据）
docker run --rm -v houseprice_redis-data:/data \
  --entrypoint sh redis:7-alpine -c 'rm -rf /data/*'

# 3. 把备份文件放回容器数据卷
docker cp ~/redis-backups/redis-YYYYMMDD-HHMMSS.rdb \
  houseprice-redis:/data/dump.rdb

# 4. 启动并验证
docker compose start redis
docker compose exec -T redis redis-cli PING
```

应用会通过 Lettuce 自动重连；验证：

```bash
docker exec houseprice-app curl -s http://127.0.0.1:8081/actuator/health
```

## 4. 云 Redis / 高可用

当前 Redis 是单容器，只能防进程意外退出，不能防整台 ECS 故障。
更推荐生产使用阿里云 Redis 版（主从/集群/多可用区）：

1. 在阿里云创建 Redis 实例，设置访问白名单；
2. 在 `.env` 配置：

   ```dotenv
   REDIS_HOST=your-redis.redis.rds.aliyuncs.com
   REDIS_PORT=6379
   REDIS_PASSWORD=...
   REDIS_SSL=true
   ```

3. 应用已支持 `spring.data.redis.ssl.enabled=${REDIS_SSL:false}`；
4. 重新创建 app / app2 / app3。

> 本机的 `redis` 容器目前仍作为默认值保留。切到云 Redis 后可以把它从
> compose 中移除，并调整 `depends_on`；这属于一次独立的迁移操作。

## 5. RDS 备份

RDS 是阿里云托管服务，备份/恢复在控制台完成：

1. 确认实例已开启自动备份，并设置合理的保留天数；
2. 在控制台创建一个恢复到临时实例的演练；
3. 用只读账号核对核心表数据；
4. 记录 RPO / RTO 和操作步骤。

应用本身不执行数据库备份，避免在低权限容器中保存 RDS 管理凭据。
