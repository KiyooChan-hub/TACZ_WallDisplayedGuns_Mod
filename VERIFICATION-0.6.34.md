# 0.6.34 / Minecraft 1.21.1 验证与部署

- 请求：适配官方 TaCZ 1.2.0，保留既有功能并本机部署。1.20.1 未修改。
- 原因：上游渲染 API 变更触发失效 Invoker；装饰枪内部 API 适配属于本项目修复职责。
- 修复：公开 GunItemTransforms；显式 MultiBufferSource 贯穿模型、配件和 Mesh 捕获；BeamRenderer 参数同步；捕获后清理委托列表；提示音使用 SoundData。保留独立模型、原枪快照、摆放、旋转/翻转、Create、会话缓存及配置逻辑。
- SBM：官方 1.2.0 保留 Bedrock 完整渲染入口，自定义模型会回退该入口；本项目继续直接捕获该路径，不引入 SBM 异步等待和 VBO 缓存。
- 基线：Java 21 / NeoForge 21.1.248 / 官方 TaCZ 1.2.0 / WTHIT 12.10.3；可选 Mesh Loader 0.2.1 仅作编译/测试依赖，没有部署或打包进本模组。
- 命令：`gradlew.bat test build --offline -PmeshLoaderJar=E:/GAME/Minecraft/Codex_Output/tacz-scope-013-build-mods/tacz-mesh-loader-neoforge-1.21.1-0.2.1.jar`
- 最终：BUILD SUCCESSFUL；51 项测试，47 通过、4 跳过、0 失败。跳过的是杜豫包 ar15_anime/ak_enact/mcx_virtus/mp5un 的真实资源案例，本机旧测试资源路径缺失。Mesh Loader 接口契约及合成三角网格测试通过。
- 新增：逐项检查配置中的 TaCZ Mixin 注入参数、静态属性、字段/方法 Shadow、Accessor、Redirect 目标；新增公共变换平移经归一化后保持几何位置/尺寸的回归。
- JAR 验证：失效 Invoker 不在产物内；没有嵌入 TaCZ/Mesh Loader 类；tacz versionRange 仍为 [0,)。未承诺兼容旧 r7 或未来 TaCZ。
- 部署设备：LAPTOP-DDENV4FM；发布前只有 HMCL 启动器运行，无 Minecraft 客户端。
- 部署：E:/GAME/Minecraft/Minecraft 1.21.1/.minecraft/mods/tacz-wall-display-1.21.1-0.6.34.jar
- SHA-256：8584DD9B16A352A103DDE4B2D33AE432E460D054FAF5C09E14A7D3E496D52E94；构建与部署文件一致，mods 内仅一个装饰枪版本。
- 旧版备份：E:/GAME/Minecraft/Codex_Output/wall-display-0.6.34-backup/tacz-wall-display-1.21.1-0.6.33.jar
- 未启动游戏；启动、现有存档画面、真实 Mesh 材质/配件、六面调整、Create 移动和实际提示音仍需人工验收。没有修改存档、配置、枪包或其他模组。
- 编译保留 NeoForge EventBusSubscriber API 废弃提示，不是编译失败；未扩大改动范围。
