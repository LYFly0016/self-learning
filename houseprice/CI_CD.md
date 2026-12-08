# CI/CD：GitHub Actions -> 阿里云 ACR -> ECS

流水线文件在仓库根目录：

```text
.github/workflows/deploy.yml
```

应用目录是 `houseprice/`，所以 workflow 中使用了
`working-directory`、`context` 和 `file` 指向子目录。

## 1. 流程

```text
push main / 手动触发
  -> GitHub Actions (ubuntu-latest)
  -> Maven 编译
  -> docker build（houseprice/Dockerfile，多阶段构建）
  -> push 阿里云 ACR（SHA + latest）
  -> SSH 到 ECS
  -> docker pull + tag houseprice:latest
  -> 依次滚动重建 app / app2 / app3（一次只替换一个实例）
  -> curl 公网 443 做健康检查
```

这也会替代当前“在服务器上用临时 Dockerfile 构建”的方式，
镜像重新变为由仓库 Dockerfile 可复现构建。

## 2. 准备阿里云 ACR

1. 在容器镜像服务控制台创建命名空间，例如 `lyfly`；
2. 创建镜像仓库，例如 `houseprice`；
3. 记录 registry 地址，例如 `registry.cn-shenzhen.aliyuncs.com`；
4. 设置仓库访问密码（或使用 RAM 用户）。

## 3. 准备部署 SSH Key

在本地生成一对专用密钥：

```bash
ssh-keygen -t ed25519 -C "github-actions-houseprice" \
  -f ~/.ssh/houseprice_deploy
```

把公钥加入 ECS：

```bash
ssh-copy-id -i ~/.ssh/houseprice_deploy.pub joker@47.119.118.213
```

获取 ECS 主机指纹：

```bash
ssh-keyscan -p 22 47.119.118.213 2>/dev/null | ssh-keygen -lf -
```

把 `SHA256:...` 填到 `ECS_HOST_FINGERPRINT`。

## 4. 配置 GitHub Secrets

在仓库 `Settings -> Secrets and variables -> Actions` 添加：

| Secret | 示例 | 说明 |
| --- | --- | --- |
| `ACR_REGISTRY` | `registry.cn-shenzhen.aliyuncs.com` | ACR registry |
| `ACR_NAMESPACE` | `lyfly` | ACR 命名空间 |
| `ACR_USERNAME` | `...` | ACR 登录用户名 |
| `ACR_PASSWORD` | `...` | ACR 登录密码 |
| `ECS_HOST` | `47.119.118.213` | ECS 公网 IP |
| `ECS_USER` | `joker` | SSH 用户 |
| `ECS_SSH_KEY` | 私钥全文 | `~/.ssh/houseprice_deploy` |
| `ECS_HOST_FINGERPRINT` | `SHA256:...` | 主机指纹 |
| `ECS_DEPLOY_PATH` | `/home/joker/linux-server-learning/houseprice` | 项目目录 |

## 5. 安全组与 SSH 来源

默认 workflow 使用 GitHub 托管 runner，通过公网 SSH 到 ECS。
GitHub runner 的公网 IP 是动态的，因此有两条路：

1. **允许 GitHub Actions 访问 22 端口**：实现简单，但安全组范围较宽；
2. **在 ECS 上安装 self-hosted runner**：更安全，runner 主动拉取任务，
   不需要对 GitHub 开放入站 SSH；把 workflow 的 `runs-on` 改成
   `self-hosted` 并去掉 SSH 步骤即可。

个人学习项目可以先用方案 1，但建议限制来源或改用 self-hosted runner。

## 6. 触发与验证

- push 到 `main` 且改动 `houseprice/**` 时自动触发；
- 也可以在 Actions 页面手动 `Run workflow`。

部署后检查：

```bash
docker compose ps
for i in 1 2 3 4 5 6; do
  curl -ksI https://127.0.0.1/cloud/house-price/index.html | grep -i x-instance
done
```

根路径 `/` 已由学习站提供，因此验证 Demo 时要访问 `/cloud/house-price/`。
workflow 的健康检查也使用该路径。镜像拉取走 ACR，不依赖 ECS 访问
Docker Hub；应用三实例会一起重建。

## 7. 常见问题

**构建阶段拉 maven/temurin 镜像慢**
GitHub 托管 runner 访问 Docker Hub 通常比 ECS 快；如果仍慢，可在
workflow 中给 Docker 配置镜像加速器，或把基础镜像同步到 ACR。

**SSH 失败**
检查安全组、`ECS_HOST_FINGERPRINT`、私钥格式和 `ECS_USER`。

**部署后 502**
查看 `docker compose ps`、`docker compose logs app app2 app3`，
确认三个实例 healthy，并在仓库根目录执行
`sudo bash deploy/setup-nginx-https.sh` 确认统一上游配置已安装。

## 8. 学习站独立发布（site/）

学习站已从 `houseprice` 拆分为独立应用，workflow 位于仓库根目录：

```text
.github/workflows/deploy-site.yml
```

流程：

```text
push main（site/** 变更）或手动触发
  -> GitHub Actions 构建 site/
  -> docker build site/Dockerfile
  -> push ACR：cloudfly-site:<sha> 与 :latest
  -> SSH 到 ECS
  -> cd $SITE_DEPLOY_PATH
  -> docker compose up -d --no-build --force-recreate site
  -> 等待 healthy + 检查 127.0.0.1:8090
```

需要新增 Secret：

| Secret | 示例 | 说明 |
| --- | --- | --- |
| `SITE_DEPLOY_PATH` | `/home/joker/linux-server-learning/site` | site 项目在 ECS 上的目录 |

`ACR_*`、`ECS_HOST`、`ECS_USER`、`ECS_SSH_KEY`、`ECS_HOST_FINGERPRINT`
与房价 Demo 的 workflow 共用。

两个 workflow 互不阻塞：

- `deploy.yml`：只监听 `houseprice/**`，滚动重建 app / app2 / app3；
- `deploy-site.yml`：只监听 `site/**`，重建 site 容器。

Nginx 统一入口只需安装一次：

```bash
cd /home/joker/linux-server-learning
sudo bash deploy/setup-nginx-https.sh
```
