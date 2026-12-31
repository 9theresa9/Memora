# Memora · 简章

**把人生，写成一本书。**

Memora（简章）是一个可自行部署的私人日记。你可以从今天的一件小事写起，也可以翻出一张老照片，补上它背后的故事。数据保存在你自己的服务器上：Java 服务负责账号、文字和照片，Vue 网页和原生 iOS 客户端用来阅读和整理。仓库不预置账号、私人档案或密码，也没有公开注册。

## 功能

- **片段箱**：来不及写完时，先把几句话和照片放进片段箱；之后整理成经历时，最初的文字和照片仍会保留。
- **拾忆 · 批量补记**：在网页版粘贴通话全文，或导入 TXT、Markdown、SRT、VTT、DOCX 文字和旧照片。按说话人和年份核对、查重后，勾选想留下的片段，存入片段箱或写入人生章节。详见[拾忆说明](docs/recall.md)。
- **人生章节与人生专题**：用「在外求学」「第一次独居」这样的名字收录一段日子；也可以把不同年份的经历排成「和家人去过的地方」这样的专题。
- **人物与足迹**：按正文中的人物、地点线索整理经历，并在本机的离线足迹图上查看地点（地图数据来自 Natural Earth）。
- **日期可以模糊**：日期可以精确到日、月或年，也可以选择「时间记不清了」。
- **感受与感悟**：事件正文和当时的感受分开保存；之后可以在原文后追加带日期的感悟，旧感悟保留。
- **照片**：每段经历最多 6 张 JPEG、PNG、HEIC 或 HEIF 照片。原片保存在私有存储中，可选用 S3 兼容对象存储。
- **搜索、珍藏与年度回望**：按地名、标签或当时写下的一句话找回记录；每年可以翻开年度回望。
- **草稿与回收站**：经历、片段和专题的文字草稿在最后一次保存后保留 7 天，草稿不含照片。误删的经历可以从回收站恢复，照片和感悟会一起回来。
- **导出与备份**：文字和照片可以打包下载为私人 ZIP。管理员可在服务器终端做完整数据库备份，支持可选的口令加密备份和空库恢复。

## 隐私边界

- 每个账号只能查看自己的记录和照片。没有公开注册、默认密码、第三方统计或公开媒体目录。
- 这不是端到端加密系统，数据库也没有应用层静态加密。拥有服务器文件权限的人可能读取内容。请使用可信主机、HTTPS、严格的目录权限和受控备份。
- 照片原片保留 EXIF，其中可能包含拍摄位置。

## 技术组成

| 部分 | 内容 |
| --- | --- |
| 后端 `src/` | Java 21、Spring Boot 4.1、Spring Security、JDBC、Flyway、MySQL 8.4 LTS；H2 仅用于 legacy 兼容和测试 |
| 网页 `frontend/` | Vue 3、TypeScript、Vite，构建后由 Java 服务在 `/app/` 提供 |
| iOS `ios/` | SwiftUI 客户端，详见 [iOS 说明](ios/README.md) |
| 契约 `contracts/`、[API.md](API.md) | 各端共享的接口说明和合成请求、响应样例 |
| 部署 | [Dockerfile](Dockerfile)、[compose.yaml](compose.yaml)、[deploy/](deploy/) 中的 systemd 与 Nginx 示例 |

Android 客户端的独有提交保留在 `android` 分支。分支分工见[分支与契约流程](docs/branches.md)。

## 仓库结构

```text
src/            Java 后端与测试
frontend/       Vue 网页前端
ios/            iOS 客户端
contracts/      跨端共享的 JSON 契约样例
docs/           功能说明、运维说明与验证记录
deploy/         systemd、Nginx、MySQL 配置示例
scripts/        构建、冒烟测试与验收脚本
API.md          公共 API 说明
DEVELOPMENT.md  开发与运维指南
```

## 快速开始

### Docker Compose

需要 Docker 与 Docker Compose。先创建不提交到 Git 的私有 `.env`，设置两个不同的密码：

```sh
umask 077
printf 'JOURNAL_DB_PASSWORD=%s\nMYSQL_ROOT_PASSWORD=%s\n' "$(openssl rand -hex 24)" "$(openssl rand -hex 24)" > .env
docker compose build
docker compose up -d mysql
# 等待 MySQL 健康检查通过，再在交互终端创建网站账号：
docker compose run --rm web --journal.command=create-owner
docker compose up -d web
```

Compose 只把端口发布在 `127.0.0.1:8080`，MySQL 不向宿主机开放端口。`create-owner` 需要交互终端，不要加 `-T`。生产环境通过主机上的 HTTPS 反向代理访问，可参考 [deploy/nginx.conf.example](deploy/nginx.conf.example)。不要执行 `docker compose down -v`，除非确定要删除数据卷并且已验证备份。

### 本地开发

构建需要 Node.js 24+、JDK 21 和 Maven 3.9+；运行需要 Java 21 和 MySQL 8.4。

```sh
./scripts/build.sh
```

产物是 `target/personal-journal-2.0.0.jar`。先按 [MySQL 运维说明](docs/mysql.md) 准备数据库，并按 [开发与运维指南](DEVELOPMENT.md#最快运行jar) 配置数据库连接、创建网站账号，然后以 dev 配置在本机运行：

```sh
java -Xms64m -Xmx512m -jar target/personal-journal-2.0.0.jar --spring.profiles.active=dev
```

浏览器打开 <http://127.0.0.1:8080/app/>。dev 配置只用于本机 HTTP 测试，不能用于公网；公网部署必须先配置 HTTPS。

只改前端时，可以先启动上面的 Java 服务，再在 `frontend/` 下运行 `npm ci && npm run dev`。开发服务器把 `/api`、`/login`、`/logout`、`/media` 代理到 `127.0.0.1:8080`。

## 文档

- [开发与运维指南](DEVELOPMENT.md)：构建、配置、部署、备份与恢复
- [公共 API](API.md) 与 [共享契约样例](contracts/)
- [分支与契约流程](docs/branches.md)
- [前端说明](frontend/README.md) 与 [iOS 客户端](ios/README.md)
- [拾忆](docs/recall.md)、[片段与人生专题](docs/memory-features.md)
- [MySQL 运维](docs/mysql.md)、[私有照片运维](docs/private-photo-operations.md)、[加密备份](docs/encrypted-backups.md)
- [安全中心](docs/security-center.md)、[服务器文字草稿](docs/server-drafts.md)、[可选 S3 与基础设施](docs/infrastructure-s3.md)

## 许可证

本项目使用 [MIT 许可证](LICENSE)。依赖和容器镜像保留各自的上游许可证，见[开发与运维指南的开源依赖一节](DEVELOPMENT.md#开源依赖)。
