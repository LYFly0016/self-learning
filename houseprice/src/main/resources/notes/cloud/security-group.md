---
title: 阿里云安全组
date: 2026-09-09
summary: 安全组入方向、出方向规则与最小权限实践。
tags: aliyun,security
---

# Aliyun ECS 安全组实践

## 1. 安全组简介

阿里云 ECS 安全组是一种虚拟防火墙，用于控制 ECS 实例的网络访问。

安全组主要控制：

* 入方向（Inbound）：谁可以访问 ECS
* 出方向（Outbound）：ECS 可以访问哪里
* 协议：TCP、UDP、ICMP 等
* 端口：例如 22、80、443、8080
* 授权对象：例如 `0.0.0.0/0` 或指定 IP

典型访问链路：

```text
Internet
    ↓
阿里云安全组
    ↓
ECS 网卡
    ↓
Linux 防火墙（UFW）
    ↓
应用监听端口
    ↓
应用程序
```

安全组只负责阿里云网络层面的访问控制，并不会自动让 ECS 上的某个端口产生服务。

---

# 2. 当前 ECS 安全组配置

最开始查看 ECS 入方向规则：

| 协议   |   端口 | 来源          | 用途   |
| ---- | ---: | ----------- | ---- |
| TCP  |   22 | `0.0.0.0/0` | SSH  |
| TCP  | 3389 | `0.0.0.0/0` | RDP  |
| ICMP |   全部 | `0.0.0.0/0` | Ping |

其中：

### TCP 22

SSH 登录 Linux ECS 使用。

当前学习阶段需要保留。

### TCP 3389

3389 通常用于 Windows RDP。

当前 ECS 是 Linux，并不需要使用 RDP，因此可以删除。

### ICMP

用于 Ping 等 ICMP 网络诊断。

例如：

```bash
ping <ECS公网IP>
```

是否开放 ICMP 不影响 TCP 22、80、443 等业务端口。

---

# 3. 安全组与应用端口

安全组开放某个端口，并不代表这个端口上一定存在服务。

例如：

```text
安全组允许 TCP 8080
```

但是 ECS 上如果没有程序监听：

```text
0.0.0.0:8080
```

那么访问：

```text
http://<ECS公网IP>:8080
```

仍然无法正常工作。

因此排查一个公网端口时，需要逐层检查。

---

# 4. 查看 ECS 端口监听情况

使用 `ss` 查看监听端口：

```bash
sudo ss -lntp
```

检查 8080：

```bash
sudo ss -lntp | grep :8080
```

如果没有任何输出，说明当前没有程序监听 8080。

---

# 5. 使用 Python 创建测试 HTTP 服务

为了验证安全组和 ECS 网络是否正常，使用 Python 临时创建 HTTP 服务：

```bash
python3 -m http.server 8080 --bind 0.0.0.0
```

启动后：

```text
Serving HTTP on 0.0.0.0 port 8080
```

其中：

```text
0.0.0.0:8080
```

表示监听所有 IPv4 网卡，而不是只监听 `127.0.0.1`。

---

# 6. 验证 ECS 本机访问

在 ECS 上执行：

```bash
curl http://127.0.0.1:8080
```

如果返回：

```html
<!DOCTYPE HTML>
<html lang="en">
...
```

说明：

```text
Python HTTP Server
        ↓
127.0.0.1:8080
        ↓
HTTP 200
```

应用本身工作正常。

---

# 7. 检查 Linux UFW

即使阿里云安全组允许访问，Linux 自己也可能存在防火墙。

查看 UFW：

```bash
sudo ufw status
```

本次最开始看到：

```text
Status: active

To                         Action      From
--                         ------      ----
22/tcp                     ALLOW       Anywhere
22/tcp (v6)                ALLOW       Anywhere (v6)
```

说明：

```text
22/tcp
```

允许访问，但是：

```text
8080/tcp
```

没有被允许。

因此公网访问 8080 时，即使阿里云安全组允许，也可能被 ECS 内部的 UFW 拦截。

---

# 8. 开放 UFW 8080

临时测试：

```bash
sudo ufw allow 8080/tcp
```

查看：

```bash
sudo ufw status
```

应该能够看到：

```text
22/tcp      ALLOW       Anywhere
8080/tcp    ALLOW       Anywhere
```

这样网络链路变成：

```text
Internet
    ↓
阿里云安全组
    ↓
ECS eth0
    ↓
UFW 允许 8080
    ↓
Python :8080
```

---

# 9. 使用 tcpdump 排查网络请求

如果公网访问仍然失败，可以使用：

```bash
sudo tcpdump -ni any tcp port 8080
```

然后从外部访问：

```text
http://<ECS公网IP>:8080/
```

如果请求到达 ECS，可以看到类似：

```text
IP x.x.x.x.12345 > <ECS-IP>.8080: Flags [S]
```

其中：

```text
[S]
```

表示 TCP SYN，也就是建立 TCP 连接的请求。

正常的 TCP 三次握手：

```text
客户端                         ECS
  |                             |
  | -------- SYN -------------> |
  | <------- SYN + ACK -------- |
  | -------- ACK -------------> |
  |                             |
  | -------- HTTP GET --------> |
  | <------- HTTP 200 --------- |
```

---

# 10. 本次实际排障过程

最开始访问：

```text
http://47.119.118.213:8080/
```

失败。

首先检查：

```bash
sudo ss -lntp | grep :8080
```

没有输出。

说明 ECS 上没有程序监听 8080。

于是启动：

```bash
python3 -m http.server 8080 --bind 0.0.0.0
```

然后：

```bash
curl http://127.0.0.1:8080
```

成功返回 HTTP 页面。

再次检查：

```bash
sudo ss -lntp | grep :8080
```

得到：

```text
LISTEN 0 5 0.0.0.0:8080 0.0.0.0:* users:(("python3",pid=643030,fd=3))
```

说明 Python 已经正常监听：

```text
0.0.0.0:8080
```

但是公网访问仍然失败。

于是使用：

```bash
sudo tcpdump -ni any tcp port 8080
```

进一步排查。

最终发现 ECS 的 UFW：

```text
22/tcp ALLOW Anywhere
```

只有 SSH 22 端口被允许，8080 没有放行。

因此增加：

```bash
sudo ufw allow 8080/tcp
```

最终完成：

```text
公网
 ↓
阿里云安全组
 ↓
ECS
 ↓
UFW
 ↓
8080
 ↓
Python HTTP Server
```

---

# 11. 安全组与 UFW 的区别

这是本次实践最重要的知识点之一。

## 阿里云安全组

位于云平台网络层：

```text
Internet
    ↓
[阿里云安全组]
    ↓
ECS
```

控制 ECS 实例的网络访问。

## UFW

位于 ECS 操作系统内部：

```text
Internet
    ↓
阿里云安全组
    ↓
ECS
    ↓
[UFW]
    ↓
应用
```

控制 Linux 本机的网络访问。

因此：

> 阿里云安全组允许 ≠ Linux 一定允许。

反过来也一样：

> Linux UFW 允许 ≠ 阿里云安全组一定允许。

必须两层都允许，应用才能从公网访问。

---

# 12. 端口访问排查方法

以后遇到：

```text
http://<IP>:8080
```

访问失败，可以按照下面顺序排查。

### 第一步：确认应用是否运行

```bash
ps aux | grep <应用>
```

### 第二步：确认端口是否监听

```bash
sudo ss -lntp | grep :8080
```

确认类似：

```text
0.0.0.0:8080
```

如果只有：

```text
127.0.0.1:8080
```

说明只能本机访问，公网无法直接访问。

### 第三步：本机访问

```bash
curl http://127.0.0.1:8080
```

如果这里都失败，优先检查应用。

### 第四步：检查 Linux 防火墙

```bash
sudo ufw status
```

以及：

```bash
sudo iptables -L -n -v
```

### 第五步：检查阿里云安全组

确认入方向存在：

```text
TCP
8080
0.0.0.0/0
```

或者更安全地限制为指定 IP。

### 第六步：使用 tcpdump

```bash
sudo tcpdump -ni any tcp port 8080
```

通过是否能看到 SYN 判断请求是否真正到达 ECS。

---

# 13. 开发环境与生产环境的区别

学习阶段可以临时：

```text
TCP 8080
0.0.0.0/0
```

但是生产环境不推荐直接把 SpringBoot 8080 暴露到公网。

更典型的架构：

```text
Internet
    ↓
80 / 443
    ↓
Nginx
    ↓
127.0.0.1:8080
    ↓
SpringBoot
```

此时：

```text
80/443
```

对公网开放。

而：

```text
8080
```

只允许本机访问。

这样可以减少直接暴露应用服务器端口的风险。

---

# 14. 安全组最小权限原则

不要为了“方便访问”把所有端口都开放：

```text
0-65535
0.0.0.0/0
```

应该遵循最小权限原则。

例如：

```text
SSH:
22/tcp
只允许自己的公网 IP

Web:
80/tcp
0.0.0.0/0

HTTPS:
443/tcp
0.0.0.0/0

SpringBoot:
8080/tcp
不直接开放公网
```

---

# 15. 测试完成后的清理

Python HTTP Server 不应该长期运行。

停止：

```text
Ctrl + C
```

删除 UFW 规则：

```bash
sudo ufw delete allow 8080/tcp
```

确认：

```bash
sudo ufw status
```

然后在阿里云安全组中删除临时的：

```text
TCP 8080
0.0.0.0/0
```

同时删除不使用的：

```text
TCP 3389
0.0.0.0/0
```

---

# 16. 本次实践总结

本次实践掌握：

* [x] 理解 ECS 安全组
* [x] 理解入方向规则
* [x] 理解 TCP / ICMP
* [x] 理解 `0.0.0.0/0`
* [x] 查看 ECS 安全组规则
* [x] 开放 ECS 端口
* [x] 使用 `ss` 检查端口监听
* [x] 使用 `curl` 验证本机 HTTP 服务
* [x] 使用 UFW 控制 Linux 端口
* [x] 使用 `tcpdump` 抓包排查网络问题
* [x] 理解阿里云安全组与 Linux UFW 的区别
* [x] 理解公网访问一个服务需要经过的完整网络链路

核心知识：

```text
公网访问一个 ECS 服务：

客户端
  ↓
公网 IP
  ↓
阿里云安全组
  ↓
ECS 网卡
  ↓
Linux 防火墙（UFW）
  ↓
监听端口
  ↓
应用程序
```

排查网络问题时，应当按照这个链路逐层定位，而不是只看应用程序本身。
