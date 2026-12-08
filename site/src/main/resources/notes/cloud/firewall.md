---
title: Ubuntu ufw 防火墙
date: 2026-08-06
summary: ufw 启停、规则配置与端口放行。
tags: linux,security
---

## ubuntu使用ufw
sudo ufw status

# 允许ssh
sudo ufw allow ssh

# 开启
sudo ufw enable

# 查看
sudo ufw status verbose

# 开放TCP 80端口
sudo ufw allow 80

# 删除
sudo ufw delete allow 80

