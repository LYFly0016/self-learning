#!/usr/bin/env bash
# 安装 Cloudfly 统一 Nginx 入口（学习站 + 房价 Demo）。
# 支持：
#   - cloudfly-dev.cn / www.cloudfly-dev.cn
#   - cloudfly-dev.com / www.cloudfly-dev.com
#   - IP / 未知 Host 使用自签证书作为 default_server
# 用法：在仓库根目录执行
#   sudo bash deploy/setup-nginx-https.sh
set -Eeuo pipefail

if [[ ${EUID} -ne 0 ]]; then
    echo "请使用 sudo 运行：sudo bash $0" >&2
    exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(dirname "$SCRIPT_DIR")"

PUBLIC_IP="${PUBLIC_IP:-47.119.118.213}"
CERT_DIR="/etc/ssl/cloudfly"
NGINX_CONF="/etc/nginx/sites-available/cloudfly"

mkdir -p "$CERT_DIR" /var/www/html

DOMAINS=("cloudfly-dev.cn" "cloudfly-dev.com")

for domain in "${DOMAINS[@]}"; do
    if [[ ! -f "$CERT_DIR/$domain/fullchain.pem" \
          || ! -f "$CERT_DIR/$domain/privkey.pem" ]]; then
        cat >&2 <<EOF
缺少 $domain 的 Nginx 证书，请先安装：
  $CERT_DIR/$domain/fullchain.pem
  $CERT_DIR/$domain/privkey.pem

例如：
  sudo install -d -m 755 $CERT_DIR/$domain
  sudo install -m 644 <证书.pem> $CERT_DIR/$domain/fullchain.pem
  sudo install -m 600 <私钥.key> $CERT_DIR/$domain/privkey.pem
EOF
        exit 1
    fi
done

if [[ ! -f "$CERT_DIR/fullchain.pem" || ! -f "$CERT_DIR/privkey.pem" ]]; then
    echo "生成自签证书（CN=$PUBLIC_IP）..."
    openssl req -x509 -nodes -newkey rsa:2048 -days 825 \
        -keyout "$CERT_DIR/privkey.pem" \
        -out "$CERT_DIR/fullchain.pem" \
        -subj "/CN=$PUBLIC_IP" \
        -addext "subjectAltName=IP:$PUBLIC_IP"
    chmod 600 "$CERT_DIR/privkey.pem"
    chmod 644 "$CERT_DIR/fullchain.pem"
else
    echo "证书已存在，跳过生成：$CERT_DIR"
fi

install -d -m 755 /etc/nginx/snippets
install -m 644 "$PROJECT_DIR/deploy/nginx/snippets/cloudfly-server-common.conf" \
    /etc/nginx/snippets/cloudfly-server-common.conf
install -m 644 "$PROJECT_DIR/deploy/nginx/snippets/cloudfly-locations.conf" \
    /etc/nginx/snippets/cloudfly-locations.conf

install -m 644 "$PROJECT_DIR/deploy/nginx/cloudfly.conf" "$NGINX_CONF"
ln -sfn "$NGINX_CONF" /etc/nginx/sites-enabled/cloudfly

# 旧配置必须移出 sites-enabled。仅在目录内改名仍会被
# include /etc/nginx/sites-enabled/* 加载，导致两个 default_server 冲突。
if compgen -G "/etc/nginx/sites-enabled/houseprice*" > /dev/null; then
    mkdir -p /etc/nginx/sites-disabled
    for old in /etc/nginx/sites-enabled/houseprice*; do
        disabled="/etc/nginx/sites-disabled/$(basename "$old").$(date +%Y%m%d-%H%M%S)"
        mv "$old" "$disabled"
        echo "已从 sites-enabled 移出旧配置：$disabled"
    done
fi

nginx -t
systemctl reload nginx

cat <<EOF

Cloudfly 统一入口配置完成：

  https://cloudfly-dev.cn/
  https://cloudfly-dev.com/
  https://$PUBLIC_IP/（自签证书，仅作 IP 回退）

启动/更新两个应用：
  cd "$PROJECT_DIR/houseprice" && docker compose up -d --build
  cd "$PROJECT_DIR/site"      && docker compose up -d --build

路径分流：
  /api/、/cloud/house-price/、/swagger-ui/、/v3/api-docs -> houseprice
  其他（/、/notes、站点静态资源）                      -> site

如果外部无法访问，请在阿里云安全组：
  1. 放行 80、443 入方向；
  2. 关闭 8080、8090 的公网入方向（应用只监听 127.0.0.1）。
EOF
