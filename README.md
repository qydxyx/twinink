# 双墨（Twinink）

两台安卓手机共用一张矢量画布。默认通过云中继用 6 位房间码配对，不必填写 IP。完整说明见 [README.zh-CN.md](README.zh-CN.md)。

- 打开工程：用 Android Studio 打开本目录，运行 `app` 模块（minSdk 26，compileSdk 36）。
- 部署云中继：`cd cloud-relay && npx wrangler deploy`，再把打印出的 `wss://…` 写入 `RelayUrls.CLOUD_DEFAULT`。
- 本地中继（可选）：`./relay/run.sh`，在应用「高级：自定义中继」里填写 `ws://10.0.2.2:8787` 或电脑的局域网 IP。
- 主屏组件和动态壁纸显示的是画布快照，不是系统锁屏上的实时落笔；用法见中文说明。
