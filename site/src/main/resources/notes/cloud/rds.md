---
title: RDS MySQL
date: 2026-09-10
summary: RDS 实例、白名单与连接配置。
tags: aliyun,rds,mysql
---

# RDS MySQL 学习笔记

## 1. RDS 是什么

RDS（Relational Database Service）是阿里云提供的关系型数据库服务。

当前使用：

```text
RDS MySQL
```

可以理解为：

> 阿里云帮我们维护的一台 MySQL 数据库服务。

传统方式：

```text
ECS
└── MySQL
```

使用 RDS：

```text
ECS
 │
 │ MySQL 协议
 ▼
RDS MySQL
```

---

# 2. 为什么使用 RDS

如果自己在 ECS 上安装 MySQL，需要自己负责：

```text
MySQL 安装
配置
升级
备份
恢复
监控
磁盘
故障处理
```

使用 RDS 后：

```text
阿里云
 │
 └── RDS
      ├── MySQL
      ├── 备份
      ├── 监控
      └── 运维能力
```

应用主要关注：

```text
数据库
表
SQL
索引
事务
```

---

# 3. 当前 RDS

当前学习使用：

```text
阿里云 RDS MySQL
```

区域与 ECS 保持在同一云环境中：

```text
深圳
cn-shenzhen
```

这样后续：

```text
ECS → RDS
```

可以通过云网络进行通信。

---

# 4. ECS 与 RDS 的关系

最重要的架构：

```text
用户
 │
 ▼
ECS
 │
 │ MySQL
 ▼
RDS MySQL
```

例如一个 SpringBoot 应用：

```text
Browser
   │
   ▼
SpringBoot
   │
   │ JDBC
   ▼
RDS MySQL
```

---

# 5. MySQL 默认端口

MySQL 默认使用：

```text
TCP 3306
```

所以 ECS 连接 RDS 时，本质上是：

```text
ECS
 │
 │ TCP 3306
 ▼
RDS
```

可以用：

```bash
nc -zv RDS地址 3306
```

检查 TCP 连接是否能够建立。

---

# 6. RDS 与 ECS 安全组的区别

需要区分：

```text
ECS 安全组
```

和：

```text
RDS 白名单 / 网络访问控制
```

它们不是同一个东西。

完整链路：

```text
ECS
 │
 │ TCP 3306
 ▼
RDS 网络入口
 │
 ▼
RDS 白名单
 │
 ▼
MySQL
```

所以：

> ECS 能联网，不代表 ECS 就一定能连接 RDS。

---

# 7. RDS 连接信息

连接 MySQL 通常需要：

```text
Host
Port
Database
Username
Password
```

例如：

```text
Host:
RDS 地址

Port:
3306

Database:
目标数据库

Username:
MySQL 用户

Password:
MySQL 密码
```

这些信息不要直接提交到 Git。

---

# 8. 使用 MySQL 客户端连接

ECS 上安装 MySQL Client：

```bash
sudo apt update
sudo apt install mysql-client
```

查看：

```bash
mysql --version
```

连接：

```bash
mysql -h RDS地址 -P 3306 -u 用户名 -p
```

执行后输入密码。

---

# 9. MySQL 连接成功

成功后通常会进入：

```text
mysql>
```

可以执行：

```sql
SELECT VERSION();
```

查看数据库版本：

```sql
SELECT VERSION();
```

查看当前数据库：

```sql
SELECT DATABASE();
```

查看数据库：

```sql
SHOW DATABASES;
```

---

# 10. 创建数据库

例如：

```sql
CREATE DATABASE cloud_demo;
```

使用数据库：

```sql
USE cloud_demo;
```

查看：

```sql
SHOW TABLES;
```

---

# 11. init.sql

当前学习目录：

```text
~/linux-server-learning/aliyun-cloud/rds/init.sql
```

可以把初始化 SQL 集中放到：

```text
rds/init.sql
```

例如：

```sql
CREATE DATABASE IF NOT EXISTS cloud_demo;

USE cloud_demo;

CREATE TABLE users (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(64) NOT NULL,
    password VARCHAR(255) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
```

实际项目中可以继续扩展。

---

# 12. 执行 SQL 文件

连接数据库：

```bash
mysql -h RDS地址 -P 3306 -u 用户名 -p
```

也可以直接执行 SQL 文件：

```bash
mysql -h RDS地址 -P 3306 -u 用户名 -p < init.sql
```

如果 SQL 文件中包含：

```sql
CREATE DATABASE ...
```

则执行后数据库和表都会被初始化。

---

# 13. SQL 初始化的意义

项目启动时，不应该手工：

```text
创建数据库
创建表
添加字段
```

而应该把初始化结构保存成 SQL：

```text
init.sql
```

这样可以：

```text
开发环境
测试环境
云服务器
```

重复部署。

后续进入 SpringBoot + MySQL 后，可以进一步学习：

```text
Flyway
Liquibase
数据库迁移
```

---

# 14. ECS → RDS 排查方法

如果 ECS 无法连接 RDS，可以按下面顺序排查。

## 第一步：确认 RDS 地址

确认：

```text
Host
Port
```

没有写错。

---

## 第二步：测试网络

```bash
nc -zv RDS地址 3306
```

如果提示连接成功，说明：

```text
TCP 网络
```

基本正常。

---

## 第三步：检查 RDS 白名单

确认 ECS 的访问来源允许。

例如：

```text
ECS 私网网段
```

或者相应的安全访问规则。

---

## 第四步：测试 MySQL 登录

```bash
mysql -h RDS地址 -P 3306 -u 用户名 -p
```

如果 TCP 能通，但是 MySQL 登录失败，需要检查：

```text
用户名
密码
数据库权限
```

---

# 15. TCP 连接和 MySQL 登录不是一回事

例如：

```bash
nc -zv RDS地址 3306
```

成功：

```text
TCP OK
```

但是：

```bash
mysql -h RDS地址 -u xxx -p
```

失败。

说明：

```text
网络层 OK
MySQL 认证层有问题
```

所以排查数据库问题应该分层：

```text
DNS / 地址
   ↓
网络
   ↓
TCP 3306
   ↓
MySQL
   ↓
用户认证
   ↓
数据库权限
   ↓
SQL
```

---

# 16. RDS 中的数据库、表、数据

MySQL 结构：

```text
RDS
└── MySQL
    ├── cloud_demo
    │   ├── users
    │   ├── orders
    │   └── ...
    │
    └── other_database
```

其中：

```text
RDS
```

是云服务。

```text
MySQL
```

是数据库引擎。

```text
Database
```

是数据库。

```text
Table
```

是表。

```text
Row
```

是数据。

---

# 17. RDS 与本地 MySQL

本地开发：

```text
SpringBoot
    │
    ▼
localhost:3306
    │
    ▼
本地 MySQL
```

部署到 ECS：

```text
SpringBoot
    │
    ▼
RDS:3306
    │
    ▼
MySQL
```

所以 SpringBoot 的数据库配置会发生变化。

例如：

```yaml
spring:
  datasource:
    url: jdbc:mysql://RDS_HOST:3306/cloud_demo
    username: YOUR_USERNAME
    password: YOUR_PASSWORD
```

实际项目中不要把真实密码提交到 Git。

---

# 18. RDS 在完整云架构中的位置

当前云学习架构：

```text
                    Internet
                       │
                       ▼
                    ECS
                       │
              ┌────────┴────────┐
              │                 │
              ▼                 ▼
             OSS              RDS
          文件存储           MySQL数据库
```

ECS：

```text
运行程序
```

OSS：

```text
保存文件
```

RDS：

```text
保存结构化数据
```

---

# 19. 为什么用户数据应该放 RDS

例如用户注册：

```text
username
password
email
created_at
```

这些属于结构化数据。

适合：

```text
MySQL
```

而用户头像：

```text
avatar.jpg
```

适合：

```text
OSS
```

所以：

```text
MySQL
    └── 用户信息 + 文件元数据

OSS
    └── 真正的文件
```

---

# 20. RDS + OSS 的典型应用

例如房产网站：

```text
用户
 │
 ▼
SpringBoot ECS
 │
 ├─────────────► RDS
 │               │
 │               ├── 用户
 │               ├── 房源
 │               ├── 房价
 │               └── 收藏
 │
 └─────────────► OSS
                 │
                 ├── 房屋图片
                 └── 其他文件
```

这就是后续实际项目可以采用的结构。

---

# 21. 当前学习中的 init.sql

当前目录：

```text
rds/
├── init.sql
└── rds.md
```

其中：

```text
init.sql
```

负责：

```text
创建数据库
创建表
插入初始化数据
```

而：

```text
rds.md
```

负责记录：

```text
RDS 概念
连接方式
网络
MySQL
SQL
排错
```

这样代码和学习笔记分离。

---

# 22. RDS 安全

数据库是最需要保护的资源之一。

不要：

```text
直接公网开放 3306
```

更合理：

```text
SpringBoot ECS
       │
       │ 内网
       ▼
     RDS
```

同时限制：

```text
允许访问来源
数据库账号权限
```

---

# 23. 数据库账号权限

不要所有应用都使用：

```text
root
```

生产环境更推荐：

```text
cloud_app
```

这种专门的应用账号。

并且只授予应用需要的权限。

例如：

```text
SELECT
INSERT
UPDATE
DELETE
```

而不是直接给所有管理权限。

---

# 24. 密码管理

不要在：

```text
Git
Markdown
代码
Shell 历史
```

中公开保存数据库密码。

例如：

```yaml
password: xxxxxx
```

如果是真实密码，不应该提交到 GitHub。

后续可以学习：

```text
环境变量
Secret Manager
配置中心
KMS
```

---

# 25. 当前实践总结

当前已经完成：

```text
创建 RDS MySQL
       ↓
配置数据库
       ↓
ECS 连接 RDS
       ↓
MySQL Client
       ↓
执行 SQL
       ↓
init.sql
```

最重要的三个云服务可以这样记：

```text
ECS
= 计算

RDS
= 数据库

OSS
= 文件 / 对象存储
```

组合起来：

```text
                   用户
                    │
                    ▼
              ┌───────────┐
              │    ECS    │
              │ SpringBoot│
              └─────┬─────┘
                    │
          ┌─────────┴─────────┐
          ▼                   ▼
    ┌───────────┐       ┌───────────┐
    │    RDS    │       │    OSS    │
    │   MySQL   │       │   文件    │
    └───────────┘       └───────────┘
```

这就是后续真正做 Web 项目时最基础的一套云架构。

---

# 26. 下一阶段

阿里云阶段结束后进入 MySQL 与 Redis：

```text
MySQL + Redis 数据层
```

重点学习：

```text
SQL
联表查询
索引
事务
事务隔离级别
慢 SQL
Redis
缓存
```

再进入 Spring Boot：

```text
SpringBoot
    ↓
用户注册 / 登录
    ↓
MySQL
    ↓
Redis Session
    ↓
OSS
    ↓
ECS 部署
    ↓
公网访问
```

最终把当前学习的：

```text
ECS
OSS
RDS
Security Group
```

真正组合成一个可以访问的 Web 后端。