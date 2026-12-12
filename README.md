# LocalArknights

《明日方舟》本地服务端，基于 Java 17、Spring Boot 和 MySQL。此仓库 fork 自 [loongling/LocalArknights](https://github.com/loongling/LocalArknights)，沿用 [AGPL-3.0](LICENSE)。

[部署与配置](docs/setup.md) · [上游更新记录](docs/CHANGELOG.md) · [配置模板](LocalArknights_rootlocation/config.example.json)

[功能与问题状态](docs/verification.md) · [Windows 开发启动器](tools/DevLauncher/README.md) · [存档同步兼容](docs/sync-compat.md) · [GM 物品核对记录](docs/gm-item-audit.md)

## 从源码运行

准备好 JDK 17 或 21 和 MySQL 8.0 以上版本。先按[部署指南](docs/setup.md#准备数据库)创建本地数据库和专用账号。在仓库根目录打开 PowerShell，首次运行时执行以下命令。

```powershell
.\mvnw.cmd clean verify
cd LocalArknights_rootlocation
if (!(Test-Path config.json)) { Copy-Item config.example.json config.json }
notepad config.json
```

填写 `database.password`，确认数据库名、账号和端口与本机一致。保存后在 **`LocalArknights_rootlocation` 目录** 启动，程序会从当前目录读取 `config.json` 和 `data/`。

```powershell
java "-Dfile.encoding=UTF-8" -jar ../target/server.jar
```

看到“启动完成”后，访问 [Windows 版本接口](http://127.0.0.1:10029/config/prod/official/Windows/version) 检查服务。用浏览器打开本地的 `LocalArknights_rootlocation/login.html` 可以注册、登录和修改密码。

仅在隔离的本地环境中使用。不要使用真实游戏账号或复用密码。首次启动会把随机生成的管理员密钥写入本地 `config.json`，请勿公开该文件、日志或玩家存档。

## 目录

| 路径 | 用途 |
| --- | --- |
| `src/main/` | 服务端代码、Spring Boot 与日志配置 |
| `src/test/` | 配置模板、网络地址展开和游戏数据加载测试，无需启动 MySQL |
| `LocalArknights_rootlocation/` | 运行目录，包含配置模板、账号管理页面和游戏数据 |
| `docs/` | 部署指南、截图与上游更新记录 |
| `target/server.jar` | Maven 生成的可执行文件，按需构建 |

## 客户端与功能范围

| 客户端 | 上游标注的支持情况 |
| --- | --- |
| 国服 Windows、Android | 2.8.01，曾兼容 2.7.61、2.7.81、2.7.91 |
| 国际服 Android | 37.7.41 |
| 国际服 Windows | 暂不支持 |
| 国服及国际服 iOS | 暂无计划 |

项目不提供客户端流量代理方法。战斗、剿灭作战和基建仍有数据缺口，集成战略的地图生成与计分可能和官服不同。卫戍协议支持开房，生息演算和危机合约尚未完成。旧版 2.4.61 存档与新版结构差异较大，迁移前请先备份并使用独立数据库验证。

![卫戍协议房间](docs/images/autochess_room.png)
