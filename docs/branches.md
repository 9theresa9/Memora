# 简章的分支与契约流程

每个 Git 分支保存完整项目快照。分工看相对集成基线的改动路径。不要为隔离分支删除目录，也不要用目录覆盖、强推或重置同步分支。

| 长期分支 | 负责的改动 | 交付方向 |
|---|---|---|
| contracts | 根目录唯一的 [API.md](../API.md)、[contracts](../contracts/) 下的普通 JSON 文件 | 共享协议、字段、样例与预期，先进入 develop |
| frontend | frontend/ 内的 Vue、TypeScript 调用与测试 | frontend → develop |
| backend | src/、pom.xml 中的 Java 服务及测试 | backend → develop |
| ios | ios/ 内的 SwiftUI、会话、媒体和 XCTest | ios → develop |
| android | 预留 android/，尚无客户端及专属测试 | 开发开始前先快进到 develop |
| develop | 集成各端，协调 CI、构建脚本、分支流程与跨端测试接线 | 审核与验证通过后按发布流程处理 |
| main | 稳定发布 | 单独审批，本阶段不更新 |

分支 `contracts` 和目录 `contracts/` 同名。检出分支用 `git switch contracts`，比较分支可写 `git diff origin/develop...origin/contracts --`，只查看目录用 `git diff -- contracts/`。

## 只审一次接口

在 contracts 上维护 [API.md](../API.md) 及共享 JSON。契约提案从 contracts 建短分支，PR 到 contracts，再由 contracts 提 PR 到 develop。不要把某一端直接合并进 contracts。协议变更优先向后兼容，先添加并验证新能力，各端支持后再单独移除旧字段。涉及公共预期和平台实现的工作拆成不同提交。实现或测试接线先在各自分支完成，经 develop 集成，再快进 contracts 取得完整测试环境。

```sh
git fetch origin
git switch -c contract/photo-example origin/contracts
# 编辑根目录 API.md 和必要的 JSON，明确列出要提交的文件
git add -- API.md contracts/photo-roundtrip.json
git commit -m "Clarify photo round trip"
python3 scripts/contract_scope.py origin/contracts HEAD
git push -u origin HEAD
# PR 合入 contracts 后，审 contracts → develop
git fetch origin
git diff --name-status origin/develop...origin/contracts --
git diff origin/develop...origin/contracts -- API.md
git diff origin/develop...origin/contracts -- contracts/
```

第二条 diff 就是单一接口文档的审阅视图。各端 README 只链接这份文档，测试读取同一组 JSON。Java 的 45 条路由从 contracts/api-routes.json 装入测试类路径，和 Spring 实际注册清单比对。photo-roundtrip.json 含公开合成 PNG、重复文件字段、类型、预期数量和片段正文。前端验证 ApiClient 的 FormData，Java 通过 MockMvc 查验原件，独立 Python 和 Swift 客户端各自走 HTTPS。样例只进测试目标。不得提交真实照片、账号、Cookie 或密钥。

## 同步及冲突处理

优先保留原提交的快进或普通 merge，避免 squash 后失去祖先关系。先检查远端 SHA 和各工作区，再执行。下例适用于已审核、CI 通过且允许直接快进的分支。启用受保护分支时走 PR。禁止绕过保护。

```sh
git fetch origin
# 仅在 contracts 包含 develop 当前提交且差异仅为契约时直接快进
git merge-base --is-ancestor origin/develop origin/contracts &&
  python3 scripts/contract_scope.py origin/develop origin/contracts &&
  git push origin refs/remotes/origin/contracts:refs/heads/develop
# 等待该次 develop 集成检查通过
git fetch origin
for branch in frontend backend ios android contracts; do
  git merge-base --is-ancestor "origin/$branch" origin/develop || { echo "保留分叉 $branch"; continue; }
  git push origin "refs/remotes/origin/develop:refs/heads/$branch" || break
done
```

有独有工作时，用 `git rev-list --left-right --count origin/develop...origin/backend` 和 `git log origin/develop..origin/backend` 核对。分叉端先把 develop 正常合入自己的工作分支，解决冲突并测试后再 PR 回 develop。contracts 分叉时先把纯契约 PR 合回 develop，再将 contracts 快进到已集成的快照。不要直接用其他端的分叉补 contracts。

旧 backend 的 fcb2c99 是本次 develop 基线的祖先。保留 review/jianzhang-backend-75e0caa 和 review/jianzhang-frontend-3b61581 两个历史分支。它们相对 7ce2185 分别有 8 和 4 个独有提交。迁移前检查 `git cherry -v origin/develop origin/review/jianzhang-backend-75e0caa` 等命令的输出。在相应端开迁移分支逐项比对已有功能，必要时用 `git cherry-pick -x <sha>` 选择移植，独立测试并 PR。提交独有不等于功能全部缺失。

## 检查与回退

- PR 不按路径过滤。iOS Simulator 在 contracts、develop、ios 的推送及所有 PR 运行，使用安装的 Xcode 与 iPhone 模拟器，禁用签名。Web 和 Java 工作流覆盖各分支推送与 PR，Java 工作流另跑隔离 HTTPS 黑盒测试。Android 分支继承完整树，通用检查不代表 Android 验收。
- Shared contracts 在涉及 contracts 的 PR 和 contracts 推送检查改动范围，例外仅为快进至已集成的 develop 快照。推送后 CI 只能报告错误，无法阻断已经发生的推送。要强制事前审核需维护者另启分支保护并要求 contract-scope。本阶段不修改仓库保护设置。
- 在仓库根目录运行 `mvn -Dtest=ApiContractTest,MemoryApiTest,MediaExportTest test`、`(cd frontend && npm ci && npm test && npm run build && npm run build:demo)`。使用 [iOS 说明](../ios/README.md) 运行隔离服务与原生测试。以相应分支与 SHA 的 Actions 日志为准。
- 契约回滚时从 contracts 新开修复分支，使用 `git revert <契约提交>`，验证后按原方向合入。实现回滚在所属端完成。回滚合并提交先确认主线父提交，再考虑 `git revert -m 1 <merge-sha>`。不要回退已推送指针，也不要顺带撤销其他端工作。
