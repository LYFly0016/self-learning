# Cloudfly 房价 Demo（houseprice）

房价数据演示应用，包含用户注册登录、本地演示房价查询和国家统计局 70 城住宅
销售价格指数。个人学习站已拆分为独立应用 [`../site/`](../site/README.md)，
统一 Nginx 入口只把 `/api/**`、`/cloud/house-price/**` 和 Swagger 转发到本项目。

## 1. 功能

- 用户注册、登录、登出、当前用户查询，密码使用 BCrypt 存储。
- 基于 Redis 的服务端 Session，多实例共享；注册/登录按 IP 限流。
- MySQL 本地演示房价数据查询。
- 国家统计局 70 城房价指数查询，带内存缓存和上游故障降级。
- 三实例 Docker 部署，由统一 Nginx 以 `least_conn` 负载均衡。
- Actuator 健康检查、Prometheus 指标、轻量告警、Redis 备份和压测脚本。
- GitHub Actions 构建镜像、推送 ACR 并滚动发布到 ECS。

## 2. 技术栈

| 分类 | 选择 |
| --- | --- |
| 语言 | Java 17 |
| 框架 | Spring Boot 4.1.1、Spring MVC |
| 持久层 | Spring Data JPA / Hibernate、MySQL（阿里云 RDS） |
| 缓存 / 会话 | Redis（Lettuce） |
| 认证 | BCrypt、Redis Session、自定义拦截器 |
| API 文档 | springdoc-openapi 3.2.0 |
| 监控 | Actuator + Micrometer Prometheus |
| 构建 | Maven Wrapper、Docker 多阶段构建 |
| 入口 | 仓库根目录 `deploy/nginx/cloudfly.conf` |

## 3. 目录结构

```text
houseprice/
├── README.md                 # 本文件
├── DEPLOY.md                 # 部署与上云
├── DISTRIBUTED.md            # 三实例、负载均衡与压测
├── CI_CD.md                  # GitHub Actions 发布流程
├── Dockerfile
├── docker-compose.yml        # app / app2 / app3 + redis
├── .env.example
├── deploy/
│   ├── backup/               # Redis / RDS 备份恢复
│   └── monitoring/           # 健康告警 systemd timer
├── scripts/                  # 压测、Redis 备份
└── src/
    ├── main/java/com/cloud/houseprice/
    │   ├── HousepriceApplication.java
    │   ├── common/           # 错误码、统一响应、异常处理、X-Instance
    │   ├── config/           # Web 拦截器、OpenAPI
    │   ├── controller/       # 认证、房价、真实指数
    │   ├── dto/ entity/ interceptor/ realdata/ repository/ service/
    ├── main/resources/
    │   ├── application.properties        # 本地配置（不提交）
    │   ├── application-example.properties
    │   └── static/cloud/house-price/     # 页面、CSS、JS
    └── test/
        ├── java/com/cloud/houseprice/HousepriceApplicationTests.java
        └── resources/application.properties   # H2 测试配置
```

## 4. 接口与页面

| 路径 | 说明 |
| --- | --- |
| `POST /api/auth/register` | 注册 |
| `POST /api/auth/login` | 登录，设置 `SESSION_ID` Cookie |
| `GET /api/auth/me` | 当前用户 |
| `POST /api/auth/logout` | 登出 |
| `GET /api/house-prices` | 本地演示房价（需登录） |
| `GET /api/house-prices/real` | 70 城真实房价指数（需登录） |
| `/cloud/house-price/index.html` | Demo 首页 |
| `/cloud/house-price/login.html` | 登录页 |
| `/cloud/house-price/register.html` | 注册页 |
| `/cloud/house-price/house-price.html` | 测试数据页 |
| `/cloud/house-price/real-house-price.html` | 70 城指数页 |
| `/swagger-ui.html`、`/v3/api-docs` | Swagger / OpenAPI |

完整请求链路与数据模型见 [../ARCHITECTURE.md](../ARCHITECTURE.md)。

## 5. 本地运行

### 5.1 准备配置

```bash
# 环境变量模板（docker compose 会自动读取 .env）
cp .env.example .env

# 直接运行 JAR / spring-boot:run 时需要 application.properties
cp src/main/resources/application-example.properties \
   src/main/resources/application.properties
```

按实际环境填写 MySQL / Redis 连接信息。`application.properties` 与 `.env`
都已被 `.gitignore` 忽略，不要提交真实密码。

### 5.2 Maven

```bash
./mvnw spring-boot:run
# 或
./mvnw -B -DskipTests package
java -jar target/houseprice-0.0.1-SNAPSHOT.jar
```

默认监听 `127.0.0.1:8080`，Actuator 管理端口 `8081`。
本机需要可用的 MySQL 和 Redis；数据库表结构不由应用自动创建。

### 5.3 Docker Compose

```bash
docker compose up -d --build
docker compose ps
docker compose logs -f app
```

Compose 会启动三个应用实例（宿主机 `127.0.0.1:8080-8082`）和一个 Redis
容器。应用与 Redis 均只绑定回环地址，对外访问统一经过 Nginx。

> Docker / CI 构建时，`Dockerfile` 会用 `application-example.properties`
> 生成容器内的 `application.properties`；本地 `application.properties` 与
> `.env` 不会进入镜像，运行时通过环境变量覆盖。

## 6. 配置

主要环境变量：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `SERVER_ADDRESS` | `127.0.0.1` | 容器内需为 `0.0.0.0` |
| `SERVER_PORT` | `8080` | 应用端口 |
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | 无 | MySQL / RDS 连接 |
| `DB_POOL_SIZE` | `5` | 每实例连接池上限 |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` | Redis 地址 |
| `REDIS_PASSWORD` | 无 | Redis 密码 |
| `REDIS_SSL` | `false` | 云 Redis TLS |
| `FORWARD_HEADERS_STRATEGY` | `none` | 前置可信 Nginx 时为 `native` |
| `JPA_SHOW_SQL` | `true` | 生产建议 `false` |
| `INSTANCE_ID` | `app1` | `X-Instance` 响应头 |
| `APP_PORT` | `8080` | Compose 映射端口 |

完整列表见 [`.env.example`](.env.example) 和 [DEPLOY.md](DEPLOY.md)。

## 7. 部署与运维

统一 Nginx 入口、证书安装和路径分流见
[`../deploy/README.md`](../deploy/README.md)。常用命令：

```bash
# 构建并启动 Demo
cd houseprice && docker compose up -d --build

# 安装 / 更新统一 Nginx
cd /home/joker/linux-server-learning
sudo bash deploy/setup-nginx-https.sh
```

| 主题 | 文档 |
| --- | --- |
| 架构与模块 | [../ARCHITECTURE.md](../ARCHITECTURE.md) |
| 首次部署、环境变量、上云检查 | [DEPLOY.md](DEPLOY.md) |
| 三实例、负载均衡、压测 | [DISTRIBUTED.md](DISTRIBUTED.md) |
| GitHub Actions、ACR、ECS Secrets | [CI_CD.md](CI_CD.md) |
| 监控告警 | [deploy/monitoring/README.md](deploy/monitoring/README.md) |
| Redis / RDS 备份恢复 | [deploy/backup/README.md](deploy/backup/README.md) |

## 8. 测试与压测

```bash
./mvnw test

python3 scripts/load_test.py --base https://127.0.0.1 \
  --requests 600 --concurrency 60
```

当前测试只有 `contextLoads()` 冒烟测试；Demo 测试使用内存 H2，不需要本地
MySQL/Redis。压测脚本只依赖 Python 标准库。
