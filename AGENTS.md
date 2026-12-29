# AGENTS.md

给在本仓库工作的 AI 编程助手的约定。面向用户的说明见 [README.md](README.md)。

## 概况

- 安卓应用，Kotlin，只用系统自带的界面控件，没有第三方运行时依赖（安装包约 100 KB）。`minSdk 29`。
- `core/` 是不依赖安卓的纯逻辑（链接解析、接口解析、MP4 修正、GIF 编码），都有单元测试；新的纯逻辑也放这里。
- `Fetcher` 联网，`ClipDecoder` 用 MediaCodec 解码，`Gallery` 存相册，`Sharing` 发送，`ClipCard` 是每段动图的卡片。

## 容易踩的坑

- X 的动图 MP4 里 `ctts` 表头写错了，安卓的 MediaExtractor 会认为文件里没有视频。下载后必须先过 `Mp4Repair`，保存 MP4 时也一样。
- `cdn.syndication.twimg.com` 从 2026 年 12 月起对所有请求返回 403，不要换回去。
- `MainActivity` 必须是 `singleTask`。用默认模式时，第二次分享可能只把旧画面切到前台，收不到新链接。
- GIF 的停留时长以百分之一秒计，要按累计时间取整（`GifMaker.delays`），否则播放速度会跑偏。

## 验证

- `./gradlew testReleaseUnitTest lintRelease assembleRelease`；编译警告视为错误。
- 界面、解码、存相册要在模拟器或真机上走一遍；发到 QQ 只能在真机上验证，汇报时说明有没有验证过。

## 其他

- 面向用户的变化写进 `CHANGELOG.md` 的 `[Unreleased]`。文档、提交信息用中文。
- 签名密钥不进仓库。
- 合并和发版由仓库所有者决定。
