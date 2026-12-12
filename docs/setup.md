# 部署与配置

[返回项目首页](../README.md) · [查看配置模板](../LocalArknights_rootlocation/config.example.json)

## 准备数据库

安装并启动 MySQL 8.0 或更高版本。Linux 用户通过 MySQL APT 仓库安装时，可参考[安装配置界面](images/mysql-install_setup.png)和[服务状态示例](images/mysql-install_finish.png)。本机部署无需对外开放 3306 端口。

用数据库管理员账号登录 MySQL，将下方占位密码换成新的随机密码，再执行 SQL。已有同名库或账号时，先确认用途，避免误用现有数据。

```sql
CREATE DATABASE arknights CHARACTER SET utf8mb4;
CREATE USER 'ark'@'localhost' IDENTIFIED BY '替换为本机专用密码';
GRANT ALL PRIVILEGES ON arknights.* TO 'ark'@'localhost';
```

程序首次启动时会创建所需的表。建议使用独立的空库，升级前先备份旧库。

## 构建

将 `JAVA_HOME` 指向 JDK 17 或 21，检查 `java -version` 使用相同版本。仓库自带 Maven Wrapper，首次构建需要联网下载 Maven 和依赖。在仓库根目录执行对应命令。

| 平台 | 构建和测试 |
| --- | --- |
| Windows PowerShell | `.\mvnw.cmd clean verify` |
| Linux / macOS | `./mvnw clean verify` |

测试使用 `config.example.json`，直接加载运行目录中的数据，无需数据库或个人配置。成功后会生成 `target/server.jar`。

## 本地配置

进入 `LocalArknights_rootlocation`，首次部署时复制 `config.example.json` 为 `config.json`。已有配置时保留本地文件，逐项对照模板补齐新增字段。请用 UTF-8 保存有效 JSON。

| 配置项 | 说明 |
| --- | --- |
| `database` | 本机默认使用 `127.0.0.1:3306`、数据库 `arknights` 和账号 `ark`。将 `password` 设为建库时设置的密码。 |
| `server.url`、`server.http` | 默认分别为 `http://127.0.0.1` 和 `10029`。模板用 `{server}:{port}` 拼接地址，URL 里不要重复填写端口。 |
| `server.ip`、`server.autochess` | 卫戍协议使用的主机地址和房间、对战端口。默认端口为 6001、6101。 |
| `server.https` | 主连接器端口，默认 36650。此字段名本身不代表已经配置 TLS。 |
| `server.GMKey` | 留空时自动生成并保存到本地配置，运行目录需可写。 |
| `yostar.mailer` | 国际服邮件配置，默认关闭。仅在需要时填写 SMTP 账号和授权码。 |
| `battle`、`pay`、`timer` | 控制掉落倍率、战斗调试、模拟支付和服务器时间。模板中的 `battle.debug` 默认开启。 |
| `pay.cashDoubleCount` | 模拟购买源石时，默认的 `false` 按 `diamondNum + plusNum` 发放，`true` 每次均按 `doubleCount` 发放。两种模式都不区分首购与复购，发放数量可能和页面标注不同。 |
| `campaign`、`basement`、`building`、`rogue` | 剿灭轮换、基建生产与订单速度、集成战略选项和载具设置。 |

配置中的本机地址用于生成客户端访问地址。部分监听器可能绑定所有网卡，请通过防火墙限制外部访问。

## 启动与检查

在 `LocalArknights_rootlocation` 下执行以下命令。Windows 终端出现乱码时可先运行 `chcp 65001`。

```sh
java "-Dfile.encoding=UTF-8" -jar ../target/server.jar
```

看到“启动完成”后，访问 [版本接口](http://127.0.0.1:10029/config/prod/official/Windows/version)。默认模板应返回包含 `clientVersion` 和 `resVersion` 的 JSON。退出服务可按 Ctrl+C。

- 找不到配置或数据文件时，确认当前目录下同时存在 `config.json` 和 `data/`。
- 无法连接数据库时，检查 MySQL 服务状态、端口、账号、密码和数据库权限。
- 端口冲突时，检查 `server.http`、`server.https` 和 `server.autochess`。账号管理页面默认访问 `http://127.0.0.1:10029`，修改 HTTP 端口后需同步更新三个 HTML 文件中的接口地址。
- 注册后需手动登录。新账号首次进入游戏若在进度达到 100% 后返回主界面，可再次点击“开始唤醒”。

本地配置、日志、备份和构建产物已加入 Git 忽略规则。上游历史提交仍保留旧配置和样本，请勿复用其中的凭据。
