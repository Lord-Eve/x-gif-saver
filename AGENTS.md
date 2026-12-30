# AGENTS.md

给在本仓库工作的 AI 编程助手的约定。面向用户的说明见 [README.md](README.md)。

## 概况

- 安卓应用，Kotlin，只用系统自带的界面控件，没有第三方运行时依赖（安装包约 150 KB）。`minSdk 29`。
- `core/` 是不依赖安卓的纯逻辑（链接解析、接口解析、MP4 修正、GIF 编码），都有单元测试；新的纯逻辑也放这里。
- `Fetcher` 联网，`ClipDecoder` 用 MediaCodec 解码，`Gallery` 存相册，`Sharing` 发送。
- 界面只有一个 `MainActivity`：首页和结果页叠在一起切换。`ClipPage.kt` 是结果页（刚转的、以前存的），`RecentWall` 是首页的“最近贴的”，`StickerView` 是歪着的白边贴纸。
- 小猫和图标由 `tools/draw_art.py` 生成，改图案改脚本，不要手改生成的 xml。
- 标题字体 `res/font/sticker.ttf` 只含用到的字。改了 `strings.xml` 要重新运行 `tools/make_font.py`，否则新字会变成系统字体。

## 容易踩的坑

- X 的动图 MP4 里 `ctts` 表头写错了，安卓的 MediaExtractor 会认为文件里没有视频。下载后必须先过 `Mp4Repair`，保存 MP4 时也一样。
- `cdn.syndication.twimg.com` 从 2026 年 12 月起对所有请求返回 403，不要换回去。
- `MainActivity` 必须是 `singleTask`。用默认模式时，第二次分享可能只把旧画面切到前台，收不到新链接。
- GIF 的停留时长以百分之一秒计，要按累计时间取整（`GifMaker.delays`），否则播放速度会跑偏。
- 卸载重装后，相册里的旧文件不再归本应用所有，查不到也删不掉，新文件会被系统改名成“… (1).gif”。`Gallery.find` 要连这种名字一起认，否则每次重存都多一个副本。
- 歪着的贴纸要先画进硬件图层再旋转（`StickerView`），直接旋转裁切会有锯齿。
- 改深浅色、字号、显示大小时系统会重建界面，靠 `MainActivity.Kept` 把正在看的内容带过去；给结果页加新状态时要一起带上。
- 重存同一条动图会换掉相册里的文件，旧 `Uri` 随之失效，长期拿着的地址用之前要过一遍 `Gallery.current`。

## 验证

- `./gradlew testReleaseUnitTest lintRelease assembleRelease`；编译警告视为错误。
- 界面、解码、存相册要在模拟器或真机上走一遍；发到 QQ 只能在真机上验证，汇报时说明有没有验证过。

## 其他

- 面向用户的变化写进 `CHANGELOG.md` 的 `[Unreleased]`。文档、提交信息用中文。
- 签名密钥不进仓库。
- 合并和发版由仓库所有者决定。
