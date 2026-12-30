# X 动图

安卓小工具：在 X 里对帖子点“分享”，选“存 GIF / MP4”，就把动图转成真正的 `.gif` 存进相册，方便当 QQ 表情用。不用登录，也不用先在浏览器里打开帖子。

## 用法

1. 在 X 里对带动图的帖子点“分享”，选“存 GIF / MP4”。第一次可能要点“更多”才能看到。
2. 自动下载、转换，并存进相册的“X动图”文件夹。
3. 点“发到 QQ”直接发给好友，或者在 QQ 表情面板里点“+”从相册添加。

也可以复制帖子链接，打开应用点“粘贴链接”。首页会显示最近存的动图，点一张可以再发一次。

- **三档大小**：1 MB、3 MB、8 MB 以内。超出时会自动缩小画面、降低帧率，播放速度不变。换档会重新转换，并替换掉相册里的旧文件。
- **保存 MP4**：动图存原片；普通视频存最高清的一档，不限时长。
- **普通视频转 GIF**：最长取前 15 秒。
- 帖子本身没有动图或视频时，会改取它引用的那条帖子。

需要安卓 10 或更新的系统。

## 限制

- 只支持公开帖子，私密账号的取不到。
- 手机要能连上 X。如果用的是分应用代理，要把本应用也加进去。
- X 自己的免登录接口在 2026 年 12 月已经关闭，查找帖子靠两个公开的第三方服务：[FxTwitter](https://github.com/FxEmbed/FxEmbed)，不行时换 [vxTwitter](https://github.com/dylanpdx/BetterTwitFix)。它们会收到帖子编号；两个都停用的话，本应用也就取不到了。视频文件直接从 X 的服务器下载，转换全在手机上完成。

## 构建

需要 JDK 17 以上和 Android SDK 36。

```
./gradlew testReleaseUnitTest assembleRelease
```

没有配置签名时用调试签名。正式签名在仓库根目录放一个 `keystore.properties`（已被 git 忽略）：

```
XGIF_KEYSTORE=/路径/x-gif-saver.jks
XGIF_KEYSTORE_PASSWORD=…
XGIF_KEY_ALIAS=xgif
```

## 许可

代码用 [MIT](LICENSE)。标题字体由[站酷快乐体](licenses/ZCOOLKuaiLe-OFL.txt)和 [Fredoka](licenses/Fredoka-OFL.txt) 裁剪合并而成，按 SIL OFL 1.1 授权。
