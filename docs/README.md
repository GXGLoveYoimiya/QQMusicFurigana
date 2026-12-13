<img src="icon.png" width="96" alt="">

# QQ Music Furigana

**简体中文** · [日本語](README.ja.md) · [English](README.en.md)

一个 LSPosed 模块，在 QQ音乐的日文歌词汉字上方标注假名（振假名）。

## 功能

- 歌词页、封面页单行歌词和底部迷你播放条都会显示注音。注音始终在对应汉字正上方居中，颜色、卡拉OK 高亮、描边都跟随歌词。
- 用 Kuromoji + UniDic 词典结合上下文分词，选出读音。
- 歌曲有罗马音歌词时，按罗马音校正读音，能标出歌里的特殊唱法（比如 運命 唱作 さだめ、本気 唱作 マジ）。
- 歌手、声优、作词作曲者、乐队等人名按内置名单标注；名单里没有的，会联网查询并缓存。
- 数字按数值和后面的量词读（１００回 ひゃっかい、４月 しがつ、1人 ひとり）。
- 中文歌词、中文翻译和中文的制作人员说明不会被标注。
- 启动 QQ音乐 时自动检查更新，有新版本时弹窗提醒（可在设置里关闭）。

## 要求

- Android 12 及以上，已 Root，装有 LSPosed（或兼容的 Xposed 框架）
- QQ音乐（在 20.9.8.8 上测试）
- 目前只在 Xiaomi 15 Pro 上实测过。其他机型理论上也能用，遇到问题欢迎在 [Issues](https://github.com/GXGLoveYoimiya/QQMusicFurigana/issues) 反馈。

## 安装

1. 从 [Releases](https://github.com/GXGLoveYoimiya/QQMusicFurigana/releases) 下载 APK 并安装。
2. 在 LSPosed 中启用模块。作用域是 QQ音乐（`com.tencent.qqmusic`），会自动勾选。
3. 强行停止 QQ音乐，再重新打开。

设置界面可以从桌面图标或 LSPosed 的模块列表打开，里面可以开关检查更新、一键重启 QQ音乐、切换界面语言。

## 联网说明

只有遇到内置词典里没有的人名或词语时，才会在 QQ音乐 进程内联网查询。发送的只有这个名字或词语本身，依次查询萌娘百科、Kotobank、日文维基百科、ニコニコ大百科。结果缓存在 QQ音乐 的私有数据目录（`qqmusicfurigana_names.tsv`）。

检查更新时会访问 GitHub 的公开接口（`api.github.com`）获取最新版本号，不发送任何其他信息。可以在设置里关闭。

## 局限

- 注音尽量准确，但不保证全对。没有罗马音歌词时，无法识别特殊读法（当て字、歌里的独特唱法）。
- 模块依赖 QQ音乐 的内部类，QQ音乐 更新后可能失效。

## 编译

需要 JDK 17+ 和 Android SDK，运行 `gradle assembleRelease` 即可。找不到签名配置时用 debug 密钥签名。

## 致谢与许可

- [Kuromoji](https://github.com/atilika/kuromoji)：Apache License 2.0
- [UniDic](https://clrd.ninjal.ac.jp/unidic/)：BSD / GPL / LGPL（本项目按 GPL 使用）
- 内置人名名单整理自日文维基百科（CC BY-SA 4.0）

本项目以 [GPL-3.0](https://github.com/GXGLoveYoimiya/QQMusicFurigana/blob/main/LICENSE) 发布，与腾讯及 QQ音乐 无关。
