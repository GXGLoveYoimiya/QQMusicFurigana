<img src="icon.png" width="96" alt="">

# QQ Music Furigana

[简体中文](README.md) · [日本語](README.ja.md) · **English**

An LSPosed module that adds furigana (reading aids) above the kanji in Japanese lyrics in QQ Music.

## Features

- Furigana is drawn above every kanji word in the lyrics view, the cover-page lyric line and the mini player. It is always centered over its own word, and it follows the lyric's colour, karaoke highlight and outline.
- Readings are chosen by context, using Kuromoji with the UniDic dictionary.
- When the song has romaji lyrics, readings are checked against them. This catches song-specific readings such as 運命 sung as *sadame*, or 本気 as *maji*.
- Artist names (singers, voice actors, composers, bands) are read from a built-in list. Names not on the list are looked up online and cached.
- Numbers are read by value, with the sound changes a following counter causes (１００回 *hyakkai*, ４月 *shigatsu*, 1人 *hitori*).
- Chinese lyrics, Chinese translations and Chinese credit lines are left alone.
- Checks for updates when QQ Music starts and shows a dialog when a new version is out (can be turned off in settings).

## Requirements

- Android 12 or later, rooted, with LSPosed (or a compatible Xposed framework)
- QQ Music (tested on 20.9.8.8)
- Only tested on a Xiaomi 15 Pro so far. Other devices should work too; if you run into problems, please open an [issue](https://github.com/GXGLoveYoimiya/QQMusicFurigana/issues).

## Installation

1. Download the APK from [Releases](https://github.com/GXGLoveYoimiya/QQMusicFurigana/releases) and install it.
2. Enable the module in LSPosed. The scope is QQ Music (`com.tencent.qqmusic`) and is set automatically.
3. Force-stop QQ Music and open it again.

The settings screen opens from the home-screen icon or from the module list in LSPosed. It lets you turn update checks on or off, restart QQ Music, and change the display language.

## Network access

Lookups run inside QQ Music only for names and words that are not in the built-in dictionaries. The name or word (nothing else) is sent to Moegirlpedia, Kotobank, Japanese Wikipedia and Niconico Pedia. Results are cached in QQ Music's private data folder (`qqmusicfurigana_names.tsv`).

The update check calls GitHub's public API (`api.github.com`) to get the latest version number. Nothing else is sent. You can turn it off in settings.

## Limitations

- Readings are a best effort. Without romaji lyrics, unusual readings (ateji, song-specific readings) can't be detected.
- The module hooks QQ Music's internal classes, so a QQ Music update may break it.

## Building

JDK 17+ and the Android SDK are required. Run `gradle assembleRelease`. If no signing config is found, the build is signed with the debug key.

## Credits & licenses

- [Kuromoji](https://github.com/atilika/kuromoji): Apache License 2.0
- [UniDic](https://clrd.ninjal.ac.jp/unidic/): BSD / GPL / LGPL (used here under the GPL)
- The built-in name list is derived from Japanese Wikipedia (CC BY-SA 4.0).

This project is released under the [GPL-3.0](https://github.com/GXGLoveYoimiya/QQMusicFurigana/blob/main/LICENSE). It is not affiliated with Tencent or QQ Music.
