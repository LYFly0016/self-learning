# Cloudfly 统一 Nginx 入口与证书安装

## 1. 域名

| 域名 | 用途 | 证书 |
| --- | --- | --- |
| `cloudfly-dev.cn`、`www.cloudfly-dev.cn` | 主访问域名 | `/etc/ssl/cloudfly/cloudfly-dev.cn/fullchain.pem` + `privkey.pem` |
| `cloudfly-dev.com`、`www.cloudfly-dev.com` | 第二访问域名 | `/etc/ssl/cloudfly/cloudfly-dev.com/fullchain.pem` + `privkey.pem` |
| `47.119.118.213` / 未知 Host | IP 回退 | `/etc/ssl/cloudfly/fullchain.pem` + `privkey.pem`（自签） |

两个域名都指向同一个 ECS 和同一套应用，通过 Nginx SNI 使用各自的证书；
路径分流和内容完全一致。

## 2. 安装域名证书

阿里云证书下载时选择 **Nginx** 格式，压缩包内通常包含：

```text
cloudfly-dev.cn.pem    # 证书链
cloudfly-dev.cn.key    # 私钥
```

证书包不提交到仓库。把阿里云下载的两个 Nginx 格式压缩包保存到仓库外
（或任意已被 `.gitignore` 忽略的位置），然后解压安装：

```bash
cd /home/joker/linux-server-learning

CERT_CN_ZIP=/path/to/cloudfly-dev.cn_nginx.zip
CERT_COM_ZIP=/path/to/cloudfly-dev.com_nginx.zip

TMP=$(mktemp -d)
unzip -q "$CERT_CN_ZIP"  -d "$TMP/cn"
unzip -q "$CERT_COM_ZIP" -d "$TMP/com"

sudo install -d -m 755 /etc/ssl/cloudfly/cloudfly-dev.cn
sudo install -d -m 755 /etc/ssl/cloudfly/cloudfly-dev.com

sudo install -m 644 "$TMP/cn/cloudfly-dev.cn.pem"   /etc/ssl/cloudfly/cloudfly-dev.cn/fullchain.pem
sudo install -m 600 "$TMP/cn/cloudfly-dev.cn.key"   /etc/ssl/cloudfly/cloudfly-dev.cn/privkey.pem
sudo install -m 644 "$TMP/com/cloudfly-dev.com.pem" /etc/ssl/cloudfly/cloudfly-dev.com/fullchain.pem
sudo install -m 600 "$TMP/com/cloudfly-dev.com.key" /etc/ssl/cloudfly/cloudfly-dev.com/privkey.pem

rm -rf "$TMP"
```

检查证书域名和有效期：

```bash
for d in cloudfly-dev.cn cloudfly-dev.com; do
  echo "=== $d ==="
  sudo openssl x509 -in "/etc/ssl/cloudfly/$d/fullchain.pem" \
    -noout -subject -dates -ext subjectAltName
done
```

当前两张证书都覆盖 `域名` 和 `www.域名`，有效期到 2027-03-07。

> `.zip`、`.key` 和包含私钥的文件不要提交到 Git。安装完成后建议把证书包移出仓库
> 或删除；`.gitignore` 已忽略 `*_nginx.zip` 和 `*.key`。

## 3. DNS 与备案

在域名 DNS 控制台添加 A 记录：

```text
cloudfly-dev.cn        A  47.119.118.213
www.cloudfly-dev.cn    A  47.119.118.213
cloudfly-dev.com       A  47.119.118.213
www.cloudfly-dev.com   A  47.119.118.213
```

如果不需要 `www`，只保留根域名记录即可；证书本身已覆盖 `www`。

两个域名都需要确认已完成 ICP 备案/接入。当前页脚展示：

```text
粤ICP备2026200568号
```

公安联网备案按域名区分（页脚带备案图标，链接到公安备案查询）：

```text
cloudfly-dev.cn   -> 粤公网安备44030002021683号
cloudfly-dev.com  -> 粤公网安备44030002021684号
```

## 4. 安装 Nginx 配置

```bash
cd /home/joker/linux-server-learning
sudo bash deploy/setup-nginx-https.sh
```

脚本会：

1. 检查两个域名证书是否存在；
2. 为 IP 回退生成自签证书（如果 `/etc/ssl/cloudfly/fullchain.pem` 不存在）；
3. 安装 `cloudfly.conf` 和两个 snippet 到 `/etc/nginx/`；
4. 把旧的 `sites-enabled/houseprice*` 移到 `/etc/nginx/sites-disabled/`；
5. `nginx -t` 后 reload。

> 旧的 `houseprice` 配置不能只改名留在 `sites-enabled/` 里，因为 Nginx 的
> `include /etc/nginx/sites-enabled/*` 仍会加载它，造成两个 `default_server`。

## 5. 验证

```bash
for host in cloudfly-dev.cn cloudfly-dev.com; do
  echo "=== $host ==="
  curl -sI "https://$host/" | head -1
  curl -s "https://$host/" | grep -o '粤ICP备2026200568号' | head -1
done

# 证书链检查（不带 -k）
openssl s_client -connect cloudfly-dev.cn:443 -servername cloudfly-dev.cn </dev/null 2>/dev/null \
  | openssl x509 -noout -subject -issuer -dates
```

预期：

- 两个域名都返回 `HTTP/2 200`；
- 首页是「Cloudfly学习总结」；
- 页脚显示 `粤ICP备2026200568号`；
- `/cloud/house-price/index.html` 仍由 Demo 提供。

## 6. 证书续期

证书到期前在阿里云重新申请/续费，下载新的 Nginx 格式证书，覆盖
`/etc/ssl/cloudfly/<domain>/` 下的 `fullchain.pem` 和 `privkey.pem`，然后：

```bash
sudo nginx -t
sudo systemctl reload nginx
```

HSTS 目前保持注释状态。确认续期流程稳定后，再考虑在
`deploy/nginx/snippets/cloudfly-server-common.conf` 中启用：

```nginx
add_header Strict-Transport-Security "max-age=300" always;
```

建议先用较短 `max-age`，验证无误后再逐步延长。

## 7. 常见问题

**Nginx reload 失败：duplicate default server**

说明 `sites-enabled/` 里仍有多个配置声明 `default_server`：

```bash
ls -l /etc/nginx/sites-enabled/
sudo mkdir -p /etc/nginx/sites-disabled
sudo mv /etc/nginx/sites-enabled/houseprice* /etc/nginx/sites-disabled/
sudo nginx -t
```

**浏览器仍显示旧页面**

确认 Nginx 已成功 reload，并检查 `/` 是否被旧配置转发给 Demo：

```bash
curl -skI https://127.0.0.1/ | head -1
# 应为 200，而不是 302 到 /cloud/house-price/index.html
```

**证书域名不匹配**

检查 `server_name` 与证书 SAN 是否一致，以及是否把请求发到了错误的 SNI
server 块。证书路径见本文第 1 节。
