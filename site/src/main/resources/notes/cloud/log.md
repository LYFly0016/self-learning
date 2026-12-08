---
title: 系统日志排查
date: 2026-08-06
summary: journalctl 与常见日志排查方法。
tags: linux,logs
---

## 系统日志排查

# 查看系统日志
journalctl

# 最近100
journalctl -n 100

# 实时
journalctl -f

# 过滤
journalctl -u ssh

# 按类型过滤
journalctl -p err
