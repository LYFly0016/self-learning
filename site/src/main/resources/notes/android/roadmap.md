---
title: Android Framework 学习路线
date: 2026-11-30
summary: 从系统启动、Binder 到 AMS/PMS/WMS 的 Android Framework 学习路线整理。
tags: android,framework,roadmap
---

这个板块用来整理 Android Framework 的学习记录。内容会按“启动链路 -> IPC -> 核心系统服务 -> 调试工具”的顺序逐步补充。

## 学习方向

- 系统启动：Bootloader、Kernel、init、Zygote、SystemServer
- Binder：ServiceManager、AIDL、一次跨进程调用的完整链路
- AMS：进程管理、Activity 启动、生命周期调度
- PMS：APK 解析、权限、安装流程
- WMS：窗口添加、布局、输入事件分发
- HAL / AIDL：Framework 与 Native 的边界
- 调试工具：dumpsys、logcat、Perfetto、systrace

## 计划产出

1. 每个主题一篇源码阅读笔记；
2. 关键流程画时序图；
3. 用 dumpsys 和日志验证自己的理解；
4. 记录实际调试中遇到的问题。

## 当前状态

学习路线整理中，后续会把源码阅读和调试记录逐步补到这里。
