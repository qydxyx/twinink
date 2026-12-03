# 双墨（Twinink）

两台安卓手机共用一张矢量画布：你在这边落笔，对面几乎同时出现。打开应用，一人点「创建房间」并把 6 位房间码发给对方，另一人输入房间码「加入」，即可在不同网络下一起画，不必填写局域网 IP。

这不是系统锁屏。系统不允许第三方应用在未解锁时接管触控，因此双墨不会（也不会尝试）画在真正的锁屏上。

## 环境要求

- JDK 17 或更高（Android Studio 自带即可）
- Android Studio（Ladybug / Meerkat 及之后的版本都可以）
- Android SDK：compileSdk / targetSdk **36**，minSdk **26**
- 部署或本地调试云中继需要 [Node.js](https://nodejs.org/) 18+，以及已登录的 Cloudflare Wrangler（仅部署时需要账号）

本仓库不包含已编译的 APK。在 Android Studio 里打开工程后即可同步 Gradle 并安装到设备。

## 用 Android Studio 打开

1. **File → Open**，选中本目录（包含 `settings.gradle.kts` 的 `twinink` 文件夹）。
2. 等待 Gradle 同步完成。若提示缺少 SDK Platform 36 或 Build-Tools，按 Studio 的提示安装即可。
3. 选一台设备或模拟器，运行 `app` 模块。
4. 调试包的 applicationId 带 `.debug` 后缀，因此可以和以后的正式包并排安装。

命令行（本机已配置 `JAVA_HOME` 和 Android SDK 时）：

```bash
export ANDROID_HOME=/path/to/Android/Sdk
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

默认中继地址写在 `app/src/main/java/cc/bw3h/twinink/util/RelayUrls.kt` 的 `CLOUD_DEFAULT`。部署云中继后，若实际 hostname 与占位不符，改这一处再编译。

## 两个人怎么用（默认：互联网配对）

1. 先把云中继部署上线（见下一节）。两边都安装同一个版本的双墨。
2. 手机 A：打开应用，在「创建房间」看到 6 位房间码，可「复制」或「分享」，然后点 **进入房间**。
3. 手机 B：在「加入房间」输入同一组码，点 **加入**。不必填 IP。
4. 顶部状态从「房间中只有你」变为「已连接 · 双人」后，两边都可以画。撤销 / 重做只作用于自己的笔迹，但会同步到对方；清空会擦掉双方的笔迹。

画布快照保存在云端该房间的 Durable Object 里。中继休眠后不会马上丢画；房间空闲且无人的 24 小时后会被清理。

如果提示「无法连接到中继」，多半是云中继尚未部署，或 `CLOUD_DEFAULT` 里的地址还没改成部署得到的 `wss://…` 地址。也可临时改用本地中继（见下文）。「房间已有两人」表示这个房间码已经被占用，换一个再试。

## 部署云中继

云中继在 `cloud-relay/`，使用 Cloudflare Workers + Durable Objects，协议与本地中继相同（v1，`/room/<CODE>`）。

```bash
cd cloud-relay
npm install
npx wrangler login          # 或预先配置 CLOUDFLARE_API_TOKEN
npx wrangler whoami         # 确认账号
npx wrangler deploy
```

部署成功后，终端会打印例如：

```text
https://twinink-relay.<你的workers子域>.workers.dev
```

把 `https` 换成 `wss`，写入 `RelayUrls.CLOUD_DEFAULT`，重新编译安装应用。不要随意猜测自定义域名；若要用已有的 `bw3h.*` 域名，请在 Cloudflare 控制台为该 Worker 单独添加路由。

健康检查：`https://twinink-relay.<子域>.workers.dev/health`

本地（无需账号）自检与调试：

```bash
cd cloud-relay
npm install
npm test                    # 启动 wrangler dev 并跑协议 / 持久化 / 过期测试
npx wrangler dev --ip 127.0.0.1 --port 8787
```

更细的说明见 `cloud-relay/README.zh-CN.md`。

## 仍可使用本地中继

同一局域网调试，或不想走云时：

1. 电脑上运行 `./relay/run.sh`（默认 `0.0.0.0:8787`），或 `cd cloud-relay && npx wrangler dev --ip 127.0.0.1 --port 8787`。
2. 在应用里打开 **高级：自定义中继**。
   - 模拟器填 `ws://10.0.2.2:8787`
   - 真机填电脑的局域网 IP，例如 `ws://192.168.1.8:8787`（防火墙放行 8787，避免访客 Wi-Fi 的 AP 隔离）
3. 点「恢复云中继」可改回默认地址。

本地 Node 中继的自检：`cd relay && npm test`。本地中继的画布只存在进程内存里，关闭进程即丢失。

## 笔迹协议（v1）

传输：JSON 文本帧，WebSocket。连接地址：

```text
wss://<host>/room/<CODE>
ws://<host>:<port>/room/<CODE>
```

也可以使用 `?code=<CODE>`。每条消息都带：

| 字段 | 含义 |
| --- | --- |
| `v` | 协议版本，当前为 `1` |
| `type` | 消息类型 |
| `msgId` | 每条消息的唯一 id |
| `ts` | 可选，Unix 毫秒时间戳 |

**笔迹（Stroke）**

```json
{
  "strokeId": "uuid",
  "authorId": "uuid",
  "color": "#FFE85D4C",
  "width": 0.012,
  "tool": "pen",
  "startedAt": 1733200000000,
  "endedAt": null,
  "points": [{ "x": 0.12, "y": 0.34, "p": 0.8, "t": 0 }]
}
```

- `tool`：`pen` 或 `eraser`（橡皮按 Destination-out 合成，不是删除已有矢量）。
- `width`：相对于画布短边的比例，例如 `0.012` 约为短边的 1.2%。
- `points[].x` / `y`：归一化到 `0..1`，旋转屏幕后仍落在相对位置。
- `points[].p`：可选压感，`0..1`。
- `points[].t`：相对 `startedAt` 的毫秒偏移。

**消息类型**

| type | 方向 | 作用 |
| --- | --- | --- |
| `hello` | 客户端 → 中继 | 加入房间，携带 `authorId`、`roomCode` |
| `welcome` | 中继 → 客户端 | 确认加入，附带 `peerCount`、`peerIds`、`snapshot` |
| `peer_join` / `peer_leave` | 中继 → 其他端 | 对方进入 / 离开 |
| `stroke_begin` | 双向（中继转发给对方） | 一笔开始，正文在 `stroke` |
| `stroke_points` | 双向 | 增量点，`strokeId` + `points` |
| `stroke_end` | 双向 | 一笔结束 |
| `undo` / `redo` | 双向 | 撤销 / 重做**自己**最近一笔（可带 `strokeId`） |
| `clear` | 双向 | 清空整张画布 |
| `snapshot` | 中继 → 客户端 | 当前可见笔迹 + 已撤销笔迹 |
| `resync` | 客户端 → 中继 | 请求再发一份 `snapshot` |
| `ack` / `error` | 中继 → 客户端 | 确认或错误（如 `room_full`） |
| `ping` / `pong` | 双向 | 心跳 |

本机先上墨，再把点增量发给对方。每个房间最多两位不同的 `authorId`；同一 `authorId` 重连会替换旧连接，并再次收到快照。

## 已知限制

- 不能在系统锁屏上画，也不能用无障碍 / 悬浮窗去“画在锁屏上”。
- 这一期没有桌面组件、动态壁纸或通知预览。
- 云中继没有账号：知道房间码即可加入（第三人会被拒绝）。不要把房间码发到公开场合。
- 空房间在空闲 24 小时后过期，快照会删除。这不是长期作品库。
- 两台手机长宽比不同时，归一化坐标会有轻微拉伸。
- 本地调试仍可使用明文 `ws://`（清单已允许 cleartext）。云端默认是 `wss://`。

## 工程结构

```text
twinink/
  app/                    Android 应用（Kotlin + Jetpack Compose + Material 3）
  cloud-relay/            Cloudflare Workers + Durable Objects 云中继
  relay/                  本地 Node.js WebSocket 中继（开发备用）
  README.zh-CN.md         本说明
```

包名：`cc.bw3h.twinink`。应用名：双墨。

## 后续可以做的

- 部署云中继并绑定你已有的域名（若需要）。
- 主屏组件、锁屏壁纸、高优先级通知，让对方抬起手机就能看到最新画面。
- 可选的房间口令或一次性邀请，降低房间码被猜中的风险。
- 历史画布、压感变宽、跨设备的联画画布（左右各一半壁纸）。
