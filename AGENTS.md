<!-- Generated: 2026-08-14 | Updated: 2026-12-11 -->

# GrandCouncil

## Purpose

**Reasonix fork 专属手机客户端**（Android / Kotlin / Jetpack Compose）—— **服务对象是我们的 fork 分支**（`Linearl/DeepSeek-Reasonix`），**不是上游通用生态**（2026-10-06 用户战略定位）。

在手机上远程连接 Reasonix serve（局域网 / 节点小宝 / 花生壳 / Tailscale / frp / 自定义隧道），查看、使用和接管远端 AI 会话。核心架构是「多 agent 适配层」：协议差异隔离在 `app/src/main/kotlin/com/grandcouncil/remote/agent/` 适配器内，UI 按能力字典（Feature）显隐功能入口。

**⚠️ 定位带来的两条授权（2026-10-06 用户战略）**：
1. **不必考虑上游兼容** —— 无需兼顾上游 DeepSeek-Reasonix 的接口 / 行为 / 降级路径；
2. **可直接接入 fork 魔改特性** —— 如**项目分组 / 会话分组**等 fork 特有语义（用户点名）；且**优先复用 fork 既有语义**（`__global__` 顶层区、项目树分组等），**不要另造一套**（否则重蹈任务 36 要收敛的「多套机制并存」覆辙）。

**⚠️ 派单纪律（2026-10-06）**：GC 域任务**派子对话修，不派 zcode**（用户指令：「GC 侧的问题你派子对话修吧，不需要拍给 zcode」）。**2026-11-28 更新**：fork 侧撤销独立 GC 开发线，zcode GC 线做 GC 开发+调试+联调，GC 域件直接派单收口。

**⚠️ 产品口径（2026-12-10 用户拍板，SSOT=根仓 `docs/reasonix/handoff/GC远程通道与营收口径-转GC线-20261210.md`）**：
1. **营收 = 教程文档（自建免费通道）+ 捐赠**；**不做官方托管转发/中继服务**（含会员制/付费节点）；
2. GC 定位 = **控制电脑为主**（远程桌面/会话续接）；手机本机跑 agent 是远期项，不在当前阶段；
3. 通道两档：零成本试水（CF Quick Tunnel/节点小宝免费版）/ 低成本稳定（Named Tunnel/Tailscale/serve 直连）——钱付给第三方通道商，不经我们手；
4. 数据面增量同步（**tl2163**）是所有通道的共同流量前提（「长对话不能全量往返」）。

**路线图**：分阶段规划见 `docs/GC路线图-分阶段规划-20261211.md`（阶段 0 收尾 → 1 增量同步 → 2 通道+教程+捐赠 → 3 接管体验完整化）；开工前先核该图与 tl 任务库时效。

## Key Files

| File | Description |
|------|-------------|
| `settings.gradle.kts` | 单模块项目（`:app`），插件仓库与依赖仓库配置（google/mavenCentral） |
| `build.gradle.kts` | 根构建脚本（AGP 9.3.1，插件全部走 version catalog） |
| `gradle.properties` | Gradle 配置（JVM 参数、AndroidX 等） |
| `gradle/libs.versions.toml` | 版本目录：2026-08 稳定依赖组合（compose BOM、retrofit/okhttp、serialization 等） |
| `README.md` | 项目简介、构建、安装与局域网联调说明 |
| `docs/GC路线图-分阶段规划-20261211.md` | 分阶段路线图（阶段 0 收尾/1 增量同步 tl2163/2 通道+教程+捐赠/3 接管完整化）——开工前先核时效 |
| `LICENSE` | GNU AGPL-3.0（自 2026-10-17 起；此前版本为 Apache License 2.0，见 `NOTICE` 与 README 许可证节） |
| `gradlew` / `gradlew.bat` | Gradle wrapper（Gradle 9.5.0） |

## Subdirectories

| Directory | Purpose |
|-----------|---------|
| `app/` | Android App 模块（全部源码与资源，见 `app/AGENTS.md`） |
| `scripts/` | 开发辅助脚本：serve 管理器、模拟器联调、UI 自动化（见 `scripts/AGENTS.md`） |
| `gradle/` | Gradle wrapper 与版本目录（见 `gradle/AGENTS.md`） |
| `docs/` | 文档：路线图、e2e 场景清单、代码问题台账、可用性评估、已知限制 + `archive-创世期-202608/`（202608 项目创世期交接/计划书/竞品调研/设计稿/UI 评测，20261212 从 temp/ 收编入库）+ `design-assets/`（图标设计源稿） |
| `temp/` | 临时工作区（已 gitignore 不入库）：`temp/ref/` 为第三方参考源码（只读，勿改）；20261212 大扫除后仅存 ref/——一次性探测产物已移根仓 `_recycle-20261212/gc-temp/`，历史文档已收编进 `docs/archive-创世期-202608/` |

## For AI Agents

### Working In This Directory

- 代码/注释/文档惯例为**中文**，保持一致性；标识符与 API 名称保持英文
- **不要修改 `temp/` 下的参考源码**（`temp/ref/opencode-mobile`、`temp/ref/paseo`、`temp/ref/rikkahub-src` 等是第三方对照基准，只读）；创世期评测报告已收编至 `docs/archive-创世期-202608/report/`
- 构建环境要点（已验证组合）：AGP 9.3.1 + Gradle 9.5.0（wrapper）+ **built-in Kotlin 2.2.10**（AGP 9 内置，`org.jetbrains.kotlin.android` 插件被 AGP 9.3 拒绝；compose/serialization 插件版本必须等于内置 Kotlin 版本）；compileSdk 37 / minSdk 26 / targetSdk 37
- 本机 Android SDK 在 `%LOCALAPPDATA%\Android\Sdk`；Gradle 依赖下载需走代理 127.0.0.1:10808（`GRADLE_OPTS`/代理环境变量）
- `README.md` 不得引用内部文档（如 `docs/archive-创世期-202608/`）——用户明确要求

### Testing Requirements

- 编译验证：`./gradlew :app:assembleDebug`（需 JDK 17+ 与 Android SDK 环境变量）
- **真机调试（USB / 无线 adb）按 `docs/GC真机调试手册-adb有线与无线-20261214.md` 执行**——配对、连接、
  装包、抓日志、截屏、权限核对的分步清单；连上后先读系统版本与权限状态再动手
- 模拟器联调：`bash scripts/dev-emulator.sh`（起 serve → 起模拟器 → 连通性验证 → 截图）；UI 自动化 `python scripts/ui-auto.py`
- 多 serve 管理：`bash scripts/serve-manager.sh list|start|stop <项目名>`（一个 serve = 一个项目，端口从 8788 起分配）
- **targetSdk 抬升或接入新 Android 版本前，逐条过官方 behavior changes**；权限类变更对照
  `javap -constants "$ANDROID_HOME/platforms/android-<N>/android.jar" 'android.Manifest$permission'`
  的新常量核对 Manifest 并补运行时申请。判例（20261214）：Android 17 / API 37 强制运行时权限
  `ACCESS_LOCAL_NETWORK`，本仓自建仓起 targetSdk=37 却未申请 → 所有版本在 Android 17 设备上
  局域网直连超时（公网正常）。申请入口见 `connection/LocalNetworkPermission.kt`。
- **模拟器绿 ≠ 真机绿**：模拟器镜像 API 版本与用户设备不同时，先列版本差再查该版本 behavior
  changes——上述判例里模拟器 android-36.1 不强制该权限，把问题掩盖了一天。
- **疑难排查纪律**：同一问题的假说被证伪 2 次以上，或现象涉及平台行为，转查官方文档/联网检索
  并用本机手段钉事实，不再纯推理堆假说。

### Common Patterns

- 网络层走 Retrofit + OkHttp + kotlinx-serialization；SSE 用 okhttp-sse
- 凭据（token/password）用 Android Keystore AES/GCM 加密落盘（`security/CredentialCipher.kt`），CookieJar 进程内共享
- DTO 统一 `ignoreUnknownKeys` 容错——serve 协议随版本演进
- 会话持有冲突（serve 返回 409）向上抛出由 UI 提示，不在客户端强抢

## Dependencies

### Internal

- 无内部模块依赖（单模块 `:app`）

### External

- AGP 9.3.1 / Gradle 9.5.0 / built-in Kotlin 2.2.10
- Jetpack Compose BOM 2026.08.00 + Material3 + Navigation Compose 2.9.8
- Retrofit 3.0.0 / OkHttp 5.4.0（含 okhttp-sse）/ kotlinx-serialization-json 1.11.0
- Kotlinx Coroutines 1.11.0 / DataStore Preferences 1.2.1 / AndroidX Biometric 1.1.0
- 运行时依赖服务：Reasonix serve（局域网/隧道连接的目标）

<!-- MANUAL: 自定义项目说明可加在此行下方（重新生成时保留） -->
