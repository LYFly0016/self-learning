---
title: Linux 进程管理
date: 2026-08-05
summary: ps、top、kill 等进程查看与管理命令。
tags: linux,process
---

# 进程管理

## 查看进程
ps aux (grep过滤)

## 查看进程资源占用
top / htop

## 创建测试进程
sleep 10000 & (休眠10000并在后台执行)
输出一个作业号和pid，可以用jobs看后台任务用fg [作业号]拉到前台执行
默认终端关闭也会跟着被杀死，如果想一直跑需要nohup sleep 10000 &

## systemctl管理服务
systemctl status docker
sudo systemctl stop docker
sudo systemctl start docker
sudo systemctl restart docker


