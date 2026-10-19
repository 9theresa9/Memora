# 简章已批准迁移约束（恢复记录）

来源：2026-10-19 父任务提供的用户授权摘要；用户已说“好了，你可以开始修改了”。本文件不是未读取的 Library DESIGN.md 原文。现有 API.md 和当前源码提供具体实现依据。

目标为 Java 21 + Spring Boot + MySQL + Flyway + JDBC 独立模块化单体，Vue 3 + TypeScript + Vite；前后端分开 review，frontend/backend 两个英文分支。保留所有功能、旧分支、API/HTML/CLI 契约和兼容格式。只处理本仓库；不访问生产、不部署、不改生产库、不合并 main。

关键不变量：owner/CSRF/X-Archive-Account；submission key 幂等和版本 CAS；草稿转换原子性；未知写入结果只读核对；私人原图磁盘；snapshot v1–v4；H2/MySQL 既有迁移；导出恢复 CLI；demo/prod 隔离。首批不改变密码策略、存储格式、垃圾回收或业务规则。

先建立架构/契约护栏，再按类型模型、媒体、archive、memory、drafts、export/recovery、前端编排推进。每批记录具体文件、测试命令/结果/跳过、提交 SHA 和剩余事项，独立 review 后提供可审核分支或 draft PR。生产会话撤销/发布不在本轮。
