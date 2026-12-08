---
title: 阿里云 ECS
date: 2026-09-10
summary: ECS 实例创建、登录与基础配置。
tags: aliyun,ecs,cloud
---

# ECS 云服务器学习笔记

## 1. ECS 是什么

ECS（Elastic Compute Service）是阿里云提供的云服务器。

可以把它理解成：

> 阿里云数据中心里的一台远程 Linux 服务器。

本地电脑负责开发，通过网络连接 ECS，在 ECS 上运行后端程序、Docker、数据库客户端、脚本等。

典型结构：

```text
Windows 本地电脑
        │
        │ SSH
        ▼
阿里云 ECS
        │
        ├── Linux
        ├── Java / Python / Node.js
        ├── Docker
        ├── ossutil
        │
        ├──────────────► OSS
        │
        └──────────────► RDS MySQL
```

---

# 2. 当前 ECS 实例

当前学习使用的是阿里云 ECS。

基本信息：

```text
实例 ID：
iZwz93w34h3om969oika1gZ

区域：
深圳（cn-shenzhen）

公网 IP：
47.119.118.213

私网 IP：
172.16.52.51

Linux 用户：
joker
```

公网 IP 主要用于：

```text
Windows → ECS
浏览器 → ECS
互联网 → ECS
```

私网 IP 主要用于云服务器内部通信，例如：

```text
ECS → RDS
ECS → 其他 ECS
ECS → 云内部服务
```

---

# 3. SSH 登录 ECS

Windows PowerShell：

```powershell
ssh joker@47.119.118.213
```

第一次连接时可能出现：

```text
The authenticity of host ... can't be established.
Are you sure you want to continue connecting?
```

输入：

```text
yes
```

然后输入 SSH 密码。

登录成功后：

```text
joker@iZwz93w34h3om969oika1gZ:~$
```

说明已经进入 ECS。

---

# 4. Linux 基础操作

## 4.1 查看当前目录

```bash
pwd
```

---

## 4.2 查看文件

```bash
ls
```

详细信息：

```bash
ls -l
```

包括隐藏文件：

```bash
ls -la
```

---

## 4.3 创建目录

```bash
mkdir test
```

递归创建：

```bash
mkdir -p ~/linux-server-learning/aliyun-cloud
```

---

## 4.4 进入目录

```bash
cd ~/linux-server-learning/aliyun-cloud
```

返回上一级：

```bash
cd ..
```

回到 Home：

```bash
cd ~
```

---

## 4.5 删除文件

```bash
rm test.txt
```

删除目录：

```bash
rm -r test
```

谨慎使用：

```bash
rm -rf
```

---

# 5. apt 软件管理

Ubuntu/Debian 系统通常使用 `apt` 管理软件。

更新软件源：

```bash
sudo apt update
```

安装软件：

```bash
sudo apt install curl
```

例如安装 Python：

```bash
sudo apt install python3
```

查看版本：

```bash
python3 --version
```

---

# 6. systemctl

Linux 中很多服务由 systemd 管理。

查看服务状态：

```bash
sudo systemctl status 服务名
```

启动：

```bash
sudo systemctl start 服务名
```

停止：

```bash
sudo systemctl stop 服务名
```

重启：

```bash
sudo systemctl restart 服务名
```

设置开机启动：

```bash
sudo systemctl enable 服务名
```

---

# 7. 查看网络端口

查看监听端口：

```bash
sudo ss -lntp
```

例如查看 8080：

```bash
sudo ss -lntp | grep :8080
```

如果看到：

```text
LISTEN 0 5 0.0.0.0:8080 0.0.0.0:* users:(("python3",pid=643030,fd=3))
```

说明：

```text
Python
    │
    └── 正在监听 TCP 8080
```

其中：

```text
0.0.0.0:8080
```

表示监听所有 IPv4 网络接口。

如果是：

```text
127.0.0.1:8080
```

则通常只能从 ECS 本机访问。

---

# 8. curl 测试服务

本机访问：

```bash
curl http://127.0.0.1:8080
```

测试 HTTP Header：

```bash
curl -I http://127.0.0.1:8080
```

如果 ECS 上运行：

```bash
python3 -m http.server 8080 --bind 0.0.0.0
```

那么可以通过：

```text
http://47.119.118.213:8080
```

访问。

---

# 9. ECS 网络访问链路

访问 ECS 上的 HTTP 服务时，并不是：

```text
浏览器
  ↓
程序
```

而是：

```text
Windows 浏览器
      │
      ▼
ECS 公网 IP
47.119.118.213
      │
      ▼
阿里云安全组
      │
      ▼
ECS 系统防火墙（例如 UFW）
      │
      ▼
ECS 网络端口
8080
      │
      ▼
应用程序
```

所以出现无法访问时，需要逐层排查。

---

# 10. ECS + 安全组 + UFW

ECS 网络访问至少可能受到两个层面的控制：

```text
阿里云安全组
        ↓
Linux UFW
        ↓
应用程序
```

例如：

```bash
sudo ss -lntp | grep :8080
```

没有结果：

> 应用根本没有监听 8080。

即使安全组放行也没用。

如果：

```bash
sudo ss -lntp | grep :8080
```

存在监听，但是外部无法访问，还需要检查：

```bash
sudo ufw status
```

例如：

```text
Status: active

22/tcp ALLOW Anywhere
```

说明 UFW 正在运行。

---

# 11. 使用 tcpdump 排查网络

可以使用：

```bash
sudo tcpdump -ni any tcp port 8080
```

然后从外部访问：

```text
http://47.119.118.213:8080
```

如果能看到类似：

```text
IP xxx.xxx.xxx.xxx > 47.119.118.213.8080:
Flags [S]
```

说明请求已经到达 ECS。

如果只有：

```text
[S]
```

不断重复，却没有正常建立 TCP 连接，则需要继续检查：

```text
安全组
UFW
路由
应用监听
```

---

# 12. 一个简单的 ECS HTTP 实验

启动临时 HTTP 服务：

```bash
cd ~
python3 -m http.server 8080 --bind 0.0.0.0
```

查看：

```bash
sudo ss -lntp | grep :8080
```

本机测试：

```bash
curl http://127.0.0.1:8080
```

然后从 Windows 浏览器访问：

```text
http://47.119.118.213:8080
```

这个实验可以验证：

```text
公网 IP
+
安全组
+
UFW
+
Linux 端口
+
HTTP 服务
```

---

# 13. ECS 项目目录

当前云学习项目：

```text
~/linux-server-learning/aliyun-cloud
```

结构：

```text
aliyun-cloud/
├── ecs.md
├── security-group.md
├── domain-dns.md
├── cloud-monitor.md
├── oss/
│   └── oss.md
└── rds/
    ├── init.sql
    └── rds.md
```

后续的 MySQL/Redis、Spring Boot 阶段可以继续在这个学习目录之外建立真正的项目目录。

---

# 14. ECS 在整个云架构中的位置

当前学习的整体关系：

```text
                    Internet
                        │
                        ▼
                  ECS 公网 IP
                        │
                ┌───────┴───────┐
                │               │
          Security Group       UFW
                │               │
                └───────┬───────┘
                        │
                    ECS Linux
                        │
              ┌─────────┴─────────┐
              │                   │
              ▼                   ▼
             OSS                RDS
          对象存储             MySQL
```

ECS 是当前整个云学习中的“计算节点”。

---

# 15. ECS 与 OSS

ECS 可以通过 OSS API 访问 OSS。

当前使用：

```text
ECS
 │
 │ RAM Role
 ▼
OSS
```

因此 ECS 上不一定需要长期保存 AccessKey。

当前实践使用了 ECS RAM Role：

```text
ECS-OSS-Access
```

然后通过 `ossutil` 访问 OSS。

具体内容见：

```text
oss/oss.md
```

---

# 16. ECS 与 RDS

ECS 可以作为应用服务器，RDS 作为数据库服务器：

```text
用户
 │
 ▼
ECS
 │
 │ MySQL TCP
 ▼
RDS MySQL
```

应用代码部署在 ECS：

```text
SpringBoot
```

数据库放在：

```text
RDS MySQL
```

这种架构比把数据库直接安装在 ECS 上更符合云服务的实际使用方式。

具体内容见：

```text
rds/rds.md
```

---

# 17. ECS 安全注意事项

## 17.1 不要长期开放不必要端口

例如：

```text
22
80
443
```

和：

```text
3306
8080
```

用途不同。

数据库端口 3306 一般不应该直接对公网开放。

---

## 17.2 SSH 不建议永久开放给所有 IP

学习阶段可以：

```text
0.0.0.0/0
```

但生产环境更推荐：

```text
固定办公 IP
VPN
堡垒机
```

等方式限制 SSH 来源。

---

## 17.3 临时测试服务完成后关闭

例如测试：

```bash
python3 -m http.server 8080 --bind 0.0.0.0
```

完成后：

```text
Ctrl + C
```

停止服务。

同时关闭对应安全组/UFW规则。

---

# 18. ECS 学习重点

这一阶段真正需要理解的不是“怎么创建一台 ECS”，而是：

```text
ECS
 │
 ├── Linux
 │
 ├── SSH
 │
 ├── 公网 IP / 私网 IP
 │
 ├── 端口
 │
 ├── Security Group
 │
 ├── UFW
 │
 ├── 应用服务
 │
 ├── OSS
 │
 └── RDS
```

最终要形成：

> “一个服务部署到 ECS 后，数据怎么存、网络怎么通、权限怎么控制。”

的整体认识。

---

# 19. ECS 常用命令速查

```bash
# 当前目录
pwd

# 查看文件
ls -la

# 查看 CPU / 内存
top

# 查看磁盘
df -h

# 查看内存
free -h

# 查看 IP
ip addr

# 查看监听端口
sudo ss -lntp

# 测试 HTTP
curl http://127.0.0.1:8080

# 查看防火墙
sudo ufw status

# 抓包
sudo tcpdump -ni any tcp port 8080

# 查看系统服务
systemctl status 服务名

# 查看当前用户
whoami

# 查看 Linux 版本
cat /etc/os-release
```

---

# 20. 本阶段总结

ECS 是整个云计算学习中的计算基础设施。

当前已经完成：

- 创建 ECS
- SSH 登录 ECS
- Linux 基础操作
- 创建学习项目目录
- 安装和使用 Linux 工具
- 配置 OSS 访问
- 连接 RDS MySQL
- 配置安全组
- 使用 UFW
- 使用 `ss` 查看端口
- 使用 `curl` 测试服务
- 使用 `tcpdump` 排查网络

当前架构：

```text
              Internet
                  │
                  ▼
              Security
                Group
                  │
                  ▼
             ECS Linux
             /       \
            /         \
           ▼           ▼
         OSS          RDS
      对象存储       MySQL
```

后续重点从“云资源怎么创建”逐渐转向：

```text
ECS
 ↓
SpringBoot
 ↓
Redis
 ↓
RDS MySQL
 ↓
OSS
 ↓
对外提供 Web/API 服务
```

这也是后续 MySQL/Redis、Spring Boot 阶段的基础。