# TACZ Wall Display

TACZ 静态装饰枪模组的独立开发仓库，当前位置为 `D:/FORK/TACZ_WallDisplayedGuns_Mod`。

- [Minecraft 1.21.1 / NeoForge](tacz-wall-display-1.21.1/README.md)：默认功能维护版本。
- [Minecraft 1.20.1 / Forge](tacz-wall-display-1.20.1/README.md)：仅在用户明确要求时同步更新。
- [CurseForge 发布说明](tacz-wall-display-1.21.1/CURSEFORGE.md)
- [依赖评估](tacz-wall-display-1.21.1/DEPENDENCIES.md)
- [迁移记录](MIGRATION.md)

两个版本均保留原有 Gradle 工程布局，分别进入子目录使用 Gradle Wrapper 构建。Minecraft 实例、TACZ 依赖及已发布制品的位置保持原样，具体要求见各子工程说明。

此仓库只维护装饰枪模组及其测试，不包含 HK416D、L119A2 等独立枪包工程。开发和提交规则见 [AGENTS.md](AGENTS.md)。

两版源码版本统一为 1.0.0。1.21.1 仅调整版本号，功能与 [0.6.38](VERIFICATION-0.6.38.md) 一致。1.20.1 同步 0.6.35 之后的按需后台准备、目镜显示修正、按原顺序绘制和内存优化，并补齐方块交互距离和姿态独立同步。Forge 联机需同时更新客户端和服务器。详见 [迁移记录](VERIFICATION-1.0.0-1.20.1.md) 和 [最终验证及部署](VERIFICATION-1.0.0-DEPLOY.md)。

## 远端仓库

唯一维护远端：[GitHub — KiyooChan-hub/TACZ_WallDisplayedGuns_Mod](https://github.com/KiyooChan-hub/TACZ_WallDisplayedGuns_Mod)。默认分支 `master`，本地 `origin` 已切换至 GitHub。迁移与核验记录见 [GitHub 迁移记录](migration/GITHUB-MIGRATION.md)。
