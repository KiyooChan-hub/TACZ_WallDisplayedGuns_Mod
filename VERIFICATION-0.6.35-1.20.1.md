# 0.6.35 / Minecraft 1.20.1 验证与部署

- 最近崩溃：`crash-2026-11-10_22.29.36-client.txt` 与 `latest.log` 指向 Wall Display 的 `GunTransformInvoker`，TaCZ 1.2.0 移除了目标私有方法。上游接口变更是触发条件，装饰枪适配由本项目修复。
- 本机官方 TaCZ 1.2.0 JAR 的 SHA-1 为 `0B91B2D09F724CDF412DA93370CD57D311E78E67`，与官方 Modrinth 发布记录一致。本机 Mesh Loader 为 `0.2.1-hotfix`。
- 将 1.21.1 的公共变换、显式缓冲、配件和 Mesh 捕获、SoundData、摆放模式改装键修复同步到 Forge 版本；保留 1.20.1 原有 Forge 特有代码与数据格式。
- `gradlew.bat test build --offline` 成功，完成 Forge 重混淆；50 项测试全部通过，无跳过或失败。新增依赖字节码契约检查覆盖 TaCZ 1.2.0 的 Mixin 目标；最终 JAR 已确认注册新改装键 Mixin 且不含失效 Invoker。
- 部署设备 `LAPTOP-DDENV4FM`；游戏客户端未运行。安装 `E:/GAME/Minecraft/Minecraft 1.20.1/.minecraft/mods/tacz-wall-display-1.20.1-forge-0.6.35.jar`，目录内仅此一个本模组 JAR。
- 构建与部署文件 SHA-256：`4EFD5E4F6D4440ADE8A3A61059EC2D4988E25900B9AFAFAE0398D57170D30ABD`。旧版备份：`E:/GAME/Minecraft/Codex_Output/wall-display-1.20.1-0.6.35-backup/tacz-wall-display-1.20.1-forge-0.6.33.jar`。
- 未启动游戏；实际模型、Mesh 材质/配件、摆放模式改装键与 Create 场景待本机实机验收。未改动存档、配置、枪包或其他模组。
