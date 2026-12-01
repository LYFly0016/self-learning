#!/usr/bin/env bash
# 安装 Houseprice Nginx HTTPS 站点（自签证书）。
# 用法：在项目根目录执行
#   sudo bash deploy/setup-nginx-https.sh
set -Eeuo pipefail

if [[ ${EUID} -ne 0 ]]; then
    echo "请使用 sudo 运行：sudo bash $0" >&2
    exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(dirname "$SCRIPT_DIR")"

PUBLIC_IP="47.119.118.213"
CERT_DIR="/etc/ssl/houseprice"
NGINX_CONF="/etc/nginx/sites-available/houseprice"

mkdir -p "$CERT_DIR" /var/www/html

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

install -m 644 "$PROJECT_DIR/deploy/nginx/houseprice.conf" "$NGINX_CONF"
ln -sfn "$NGINX_CONF" /etc/nginx/sites-enabled/houseprice

nginx -t
systemctl reload nginx

echo
echo "HTTPS 配置完成：https://$PUBLIC_IP/"
echo "如果外部无法访问，请在阿里云安全组："
echo "  1. 放行 80、443 入方向；"
echo "  2. 关闭 8080 的公网入方向（应用现在只监听 127.0.0.1）。"
