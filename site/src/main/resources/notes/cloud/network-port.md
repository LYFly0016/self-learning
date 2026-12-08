---
title: 端口与网络排查
date: 2026-08-05
summary: ss 查看端口监听、网络连接与排查思路。
tags: linux,network
---

## 端口管理

# 查看监听端口
ss -tunlp

# 查看docker端口
docker ps

# 查看端口
lsof -i:22

