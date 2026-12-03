# 双墨云中继

Cloudflare Workers + Durable Objects 实现的跨网房间中继，协议与本地 `relay/` 相同（v1，`/room/<CODE>`）。

每个房间码对应一个 Durable Object：最多两人，画布快照写入 DO 存储（休眠后不会立刻丢画），空房间在空闲 24 小时后过期。

## 本地自检（无需 Cloudflare 账号）

```bash
cd cloud-relay
npm install
npm test
```

本地调试：

```bash
npx wrangler dev --ip 127.0.0.1 --port 8787
```

然后把应用「高级：自定义中继」改成 `ws://10.0.2.2:8787`（模拟器）或电脑的局域网 IP。

## 部署到 Cloudflare

需要已登录的 Wrangler（`npx wrangler login` 或配置 `CLOUDFLARE_API_TOKEN`）。

```bash
cd cloud-relay
npm install
npx wrangler whoami    # 确认账号
npx wrangler deploy
```

部署成功后，终端会打印类似：

```text
https://twinink-relay.<你的workers子域>.workers.dev
```

把其中的 `https` 换成 `wss`，写入：

`app/src/main/java/cc/bw3h/twinink/util/RelayUrls.kt` 的 `CLOUD_DEFAULT`

然后重新编译安装应用。不要把这个中继绑到随意猜测的自定义域名；若要用 `bw3h.*` 域名，请在 Cloudflare 控制台为该 Worker 单独添加路由。

健康检查：`https://twinink-relay.<子域>.workers.dev/health`

## 说明

- 房间码即可加入，没有账号。知道房间码的人可以进入（第三人会被 `room_full` 拒绝）。
- 空闲 24 小时且房间内无人时，快照会被删除。
- Durable Objects 与 Workers 请求按 Cloudflare 账号计费；两人涂鸦的量通常很小。
