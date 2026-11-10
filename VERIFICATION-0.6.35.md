# 0.6.35 / Minecraft 1.21.1 验证与部署

- 用户需求：修复摆放模式中无法打开 TaCZ 改装界面，并部署到本机。
- 原因：官方 TaCZ 1.2.0 的 `GunInputHandler.onPress` 在遍历绑定键之前检查 `InputExtraCheck.isInGame`。摆放模式通过 `GunInputMixin` 使该检查返回 false，导致原有 `RefitKeyMixin` 的改装例外永远不可达。
- 修复：在 `onPress` 入口，仅当现有 `PlacementClient.interceptGun()` 生效且按键匹配当前 `RefitKey.REFIT_KEY` 绑定时调用原生 `RefitKey.onRefitPress()`，随后结束本次分发。改装函数继续执行自身的旁观、持枪、蓄力及配件锁检查。未引入新的通用输入门禁。
- 构建：Java 21 / NeoForge 21.1.248 / 官方 TaCZ 1.2.0；离线 `gradlew.bat test build` 成功。
- 测试：51 项中 47 通过、4 项杜豫真实枪包资源缺失跳过、0 失败；TaCZ Mixin 接口契约包含新注入点。JAR 已确认打包并注册 `RefitDispatchMixin`。
- 部署：设备 LAPTOP-DDENV4FM，目标客户端退出后将 `tacz-wall-display-1.21.1-0.6.35.jar` 安装至 `E:/GAME/Minecraft/Minecraft 1.21.1/.minecraft/mods/`，目录内仅此一个本模组 JAR。构建与部署文件 SHA-256 均为 `148996DBA8131A04B6D9845FC114F3455DBC00EE58EA7FA09E37E7CA9EA4D53C`。
- 旧版备份：`E:/GAME/Minecraft/Codex_Output/wall-display-0.6.35-backup/tacz-wall-display-1.21.1-0.6.34.jar`。
- 未启动游戏；改装键实际输入和界面显示待本机实机验收。本轮未修改 1.20.1、存档、配置、枪包或其他模组。
