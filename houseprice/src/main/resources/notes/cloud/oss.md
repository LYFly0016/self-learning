---
title: OSS 对象存储
date: 2026-09-10
summary: Bucket、权限与对象上传的基础实践。
tags: aliyun,oss,storage
---

# OSS 对象存储学习笔记

## 1. OSS 是什么

OSS（Object Storage Service）是阿里云的对象存储服务。

它主要用来保存：

```text
图片
视频
文档
安装包
日志
备份文件
静态资源
```

与普通 Linux 文件系统不同，OSS 是面向对象存储设计的。

可以简单理解成：

```text
ECS
 │
 │ 上传 / 下载
 ▼
OSS Bucket
 ├── 图片
 ├── 文件
 ├── SQL
 ├── APK
 └── 其他对象
```

---

# 2. OSS 的基本概念

OSS 最核心的几个概念：

```text
Region
Bucket
Object
Endpoint
AccessKey / RAM Role
```

---

# 3. Bucket

Bucket 可以理解成 OSS 中的一个存储空间。

当前学习使用：

```text
Bucket:
yunfei-cloud-dev
```

可以把它理解成：

```text
yunfei-cloud-dev
│
├── hello-cloud.txt
├── week2/
│   └── init.sql
└── ...
```

---

# 4. Region

OSS Bucket 创建时需要选择地域。

当前使用：

```text
深圳
cn-shenzhen
```

---

# 5. Endpoint

当前 OSS Endpoint：

```text
oss-cn-shenzhen.aliyuncs.com
```

Endpoint 可以理解成：

> 客户端访问 OSS 服务时使用的服务地址。

---

# 6. Object

OSS 中实际保存的文件称为 Object。

例如：

```text
hello-cloud.txt
```

或者：

```text
week2/init.sql
```

都是 Object。

因此：

```text
Bucket
    │
    ├── Object 1
    ├── Object 2
    └── Object 3
```

---

# 7. Bucket 与目录

OSS 本质上并不像 Linux 文件系统那样真正存在目录。

例如：

```text
week2/init.sql
```

更准确地说，这是 Object Key：

```text
week2/init.sql
```

前面的：

```text
week2/
```

只是 Key 的前缀。

所以 OSS 更接近：

```text
Bucket
  ↓
Object Key
  ↓
Object Data
```

---

# 8. 当前 OSS 实践

已经完成：

```text
创建 Bucket
    ↓
上传 hello-cloud.txt
    ↓
创建 ECS RAM Role
    ↓
让 ECS 获得 OSS 权限
    ↓
ECS 安装 ossutil
    ↓
ECS 访问 OSS
    ↓
上传 / 下载文件
```

---

# 9. RAM Role

如果 ECS 直接使用 AccessKey：

```text
ECS
 │
 ├── AccessKey ID
 └── AccessKey Secret
```

存在长期凭证泄露风险。

更推荐：

```text
ECS
 │
 ▼
RAM Role
 │
 ▼
OSS
```

当前创建的 RAM Role：

```text
ECS-OSS-Access
```

并给它配置 OSS 权限。

这样 ECS 可以通过实例角色获取临时访问凭证。

---

# 10. 为什么 ECS + RAM Role 很重要

例如 SpringBoot 应用部署到 ECS 后，需要上传用户头像：

```text
用户
 │
 ▼
SpringBoot
 │
 │ 上传图片
 ▼
OSS
```

如果把 AccessKey Secret 直接写在代码里：

```java
String accessKeySecret = "xxxx";
```

非常危险。

更好的方式：

```text
ECS
 │
 ▼
RAM Role
 │
 ▼
OSS
```

应用只需要调用 OSS SDK。

---

# 11. ossutil

`ossutil` 是阿里云提供的 OSS 命令行工具。

可以用它进行：

```text
上传
下载
删除
查看 Bucket
查看 Object
```

等操作。

当前 ECS 上使用的是：

```text
ossutil
```

版本：

```text
1.7.19
```

---

# 12. ossutil 配置

传统方式可以通过 AccessKey 配置。

但是当前 ECS 使用的是 RAM Role，因此使用 ECS RAM 身份获取临时凭证。

当前配置中涉及：

```text
[AkService]
ecsAk=...
```

实际的临时凭证属于敏感信息，不应该写入 Git 仓库或者公开笔记。

---

# 13. 查看 OSS

基本思路：

```text
ossutil
   ↓
OSS Endpoint
   ↓
Bucket
```

例如当前 Bucket：

```text
oss://yunfei-cloud-dev
```

---

# 14. 上传文件

基本格式：

```bash
ossutil cp 本地文件 oss://Bucket/目标路径
```

例如：

```bash
ossutil cp hello-cloud.txt oss://yunfei-cloud-dev/hello-cloud.txt
```

上传到目录前缀：

```bash
ossutil cp init.sql oss://yunfei-cloud-dev/week2/init.sql
```

---

# 15. 下载文件

基本格式：

```bash
ossutil cp oss://Bucket/Object 本地路径
```

当前实际测试：

```bash
ossutil cp oss://yunfei-cloud-dev/week2/init.sql /tmp/oss-test/init.sql
```

下载完成后可以：

```bash
cat /tmp/oss-test/init.sql
```

验证文件内容。

---

# 16. OSS 与 ECS 的关系

当前架构：

```text
             阿里云
                │
       ┌────────┴────────┐
       │                 │
      ECS               OSS
       │                 │
       └──────访问───────┘
```

ECS 负责：

```text
计算
运行程序
处理请求
```

OSS 负责：

```text
保存文件
```

这就是典型的：

```text
计算和存储分离
```

---

# 17. 为什么不用 ECS 本地磁盘保存所有文件

假设网站有用户头像：

```text
用户 A → avatar.jpg
用户 B → avatar.jpg
用户 C → avatar.jpg
```

如果全部存 ECS：

```text
ECS
 └── /data/avatar/
```

应用服务器需要自己处理：

```text
磁盘空间
备份
扩容
迁移
文件访问
```

如果使用 OSS：

```text
ECS
 │
 │ API
 ▼
OSS
 └── avatar/
```

文件存储和计算服务器解耦。

---

# 18. OSS 在 Web 项目中的典型架构

后续 SpringBoot 项目可能采用：

```text
浏览器
   │
   ▼
SpringBoot
   │
   ├──────────► RDS MySQL
   │
   └──────────► OSS
```

MySQL 保存：

```text
用户 ID
文件 URL
文件名称
文件类型
上传时间
```

OSS 保存：

```text
真正的文件内容
```

例如：

```text
MySQL

id = 1001
file_name = avatar.jpg
oss_key = avatar/1001/avatar.jpg
```

而：

```text
OSS

avatar/1001/avatar.jpg
```

保存真正的图片。

---

# 19. OSS 权限

OSS 权限通常涉及：

```text
RAM
Bucket Policy
Object ACL
RAM Role
AccessKey
```

当前阶段重点先理解：

```text
身份认证
     ↓
RAM Role
     ↓
OSS 权限
     ↓
访问 Bucket
```

不要为了方便直接给所有用户：

```text
AliyunOSSFullAccess
```

生产环境应该遵循最小权限原则。

例如应用只需要：

```text
读取某个 Bucket
上传某个目录
```

就不应该拥有：

```text
删除所有 Bucket
修改所有 OSS 配置
```

等权限。

---

# 20. OSS 与公网访问

OSS Object 可以根据 Bucket / Object 的访问控制策略决定是否能够公网访问。

但是：

> “能通过 ossutil 操作 OSS”和“浏览器能直接访问 Object”是两个不同问题。

前者主要涉及：

```text
身份认证
权限
```

后者还涉及：

```text
Bucket / Object 访问控制
```

因此实际项目中不能简单地把 Bucket 全部设置为公开。

---

# 21. OSS 安全注意事项

不要把以下内容提交到 Git：

```text
AccessKey ID
AccessKey Secret
临时凭证
RAM 凭证
```

尤其不要：

```bash
cat ~/.ossutilconfig
```

然后直接复制到 GitHub。

应该：

```text
凭证
 ↓
环境变量 / RAM Role / Secret 管理
 ↓
程序
```

---

# 22. 当前实践目录

ECS：

```text
~/linux-server-learning/week2-aliyun-cloud/oss
```

其中：

```text
oss/
└── oss.md
```

---

# 23. OSS 常见使用场景

## 图片

```text
用户头像
商品图片
车辆图片
房源图片
```

## 视频

```text
短视频
课程视频
监控视频
```

## 文件

```text
PDF
Excel
Word
APK
安装包
```

## 备份

```text
数据库备份
日志
配置文件
```

---

# 24. 当前实践总结

本阶段已经完成：

```text
创建 Bucket
     ↓
上传文件
     ↓
创建 ECS RAM Role
     ↓
ECS 获取 RAM 身份
     ↓
安装 ossutil
     ↓
ECS → OSS
     ↓
上传 / 下载 init.sql
```

最重要的认识：

```text
ECS = 计算

OSS = 文件 / 对象存储

RDS = 数据库
```

后续 Web 项目可以组合成：

```text
             Web 用户
                 │
                 ▼
              ECS
           SpringBoot
            /       \
           /         \
          ▼           ▼
        RDS          OSS
       MySQL        文件存储
```