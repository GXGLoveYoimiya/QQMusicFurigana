<img src="icon.png" width="96" alt="">

# Re:QQ Music

[简体中文](README.md) · [日本語](README.ja.md) · **English**

> Formerly QQ Music Furigana. Renamed to Re:QQ Music in 1.4, with the package name changed to `com.gxgloveyoimiya.reqqmusic` (see "Upgrading from an older version" below).

An LSPosed module that improves Japanese lyric furigana, local song matching and player display in QQ Music. Except for "Furigana for Japanese lyrics", each feature has its own toggle and is off by default.

## Features

### Furigana for Japanese lyrics

- Furigana is drawn above every kanji word in the lyrics view, the cover-page lyric line and the mini player. It is always centered over its own word, and it follows the lyric's colour, karaoke highlight and outline.
- Readings are chosen by context, using Kuromoji with the UniDic dictionary.
- When the song has romaji lyrics, readings are checked against them. This catches song-specific readings such as 運命 sung as *sadame*, or 本気 as *maji*.
- Artist names (singers, voice actors, composers, bands) are read from a built-in list. Names not on the list are looked up online and cached.
- Numbers are read by value, with the sound changes a following counter causes (１００回 *hyakkai*, ４月 *shigatsu*, 1人 *hitori*).
- Chinese lyrics, Chinese translations and Chinese credit lines are left alone.

### Local song matching

- **Auto matching**, choose one of three modes:
  - QQ Music default: Leaves QQ Music's auto matching unchanged.
  - QQ Music matching with safeguards: Keeps QQ Music's auto matching, but rejects results whose duration differs too much or that are karaoke, live, other-language or other versions. Songs you matched manually or restored are not overwritten.
  - Match with the module: Disables QQ Music's built-in matching and lets the module search and judge by title, artist and duration, excluding covers, reuploads, DJ, speed-changed, karaoke, live, other-language and other versions. Songs that cannot be decided are listed under "Songs to confirm" for you to choose.
- **AI match decisions** (only available when "Match with the module" is selected): When the rules cannot decide, sends the local song details and search results to the AI API you configure and lets it pick. Just paste an API key to auto-detect the provider (DeepSeek, Qwen, Kimi, Zhipu, Google Gemini, OpenAI, OpenRouter, Claude, etc.) and choose a model from the list; you can also specify a provider manually or enter any OpenAI-compatible API. If the AI API cannot be reached, calls are paused for 10 minutes and the rules decide in the meantime, so songs do not each wait for a timeout.
- **Manual matching**: Tap the cover or title in a local song's menu to open the matching panel, where you can search for and select a song to match, restore the match, or let the module re-match automatically.
- **Songs to confirm**: Open "songs to confirm" in the matching panel and choose, song by song, "Choose", "Keep" or "Don't match". When a manual "Re-match automatically" leaves songs to confirm, this list opens directly.
- **Match all local songs automatically**: Matches all unmatched local songs in the background after QQ Music starts.
- Cleans up titles before searching by stripping track numbers, underscores, and labels such as Mastering / Hi-Res / file formats. Automatically refreshes the cover, lyrics and thumbnail after matching.

### Local files

- **Local song tag fix**: Re-reads the title, artist and album with the system parser to fix missing or garbled tags when QQ Music reads them (such as Japanese MP3 tags). When a file has no tags, removes the track number from the file name.
- **Tell imported songs from downloads**: Files downloaded from QQ Music, decoded and then imported yourself still carry a QQ Music song ID, so QQ Music treats them as its own downloads. When enabled, songs outside the QQ Music download folder (qqmusic/song) are treated as imported local songs and matched to the song the ID points to. Songs already misrecognized are converted when QQ Music starts, without affecting playlists such as "我喜欢". QQ Music encrypted formats are still recognized.

### Player

- **Enhanced chorus marker**: Shows the chorus marker on the player progress bar in a clear color (semi-transparent gray by default), aligned to where the chorus starts, so it stays visible on every theme. You can also set a custom color and transparency (via color picker or by entering a color code).

### Other

- Automatically checks for updates when QQ Music starts and shows a dialog when a new version is out (can be turned off in settings).

## Requirements

- Android 12 or later, rooted, with LSPosed (or a compatible Xposed framework)
- QQ Music (tested on 20.9.8.8 and 21.0.6.8)
- Only tested on a Xiaomi 15 Pro so far. Other devices should work too; if you run into problems, please open an [issue](https://github.com/GXGLoveYoimiya/ReQQMusic/issues).

## Installation

1. Download the APK from [Releases](https://github.com/GXGLoveYoimiya/ReQQMusic/releases) and install it.
2. Enable the module in LSPosed. The scope is QQ Music (`com.tencent.qqmusic`) and is set automatically.
3. Force-stop QQ Music and open it again.

The settings screen opens from the home-screen icon or from the module list in LSPosed. It lets you toggle features on or off, check for updates, restart QQ Music with one tap, and change the display language.

### Upgrading from an older version (QQ Music Furigana)

Version 1.4 uses a new package name, so it installs as a new app and will not overwrite the old version:

1. Install 1.4, enable Re:QQ Music in LSPosed, and select QQ Music in its scope.
2. Uninstall the old QQ Music Furigana (or at least disable it in LSPosed) so the two modules don't take effect at the same time.
3. Force-stop QQ Music and open it again.

Settings from the old version are not migrated and need to be configured again. Cached artist name readings will continue to be used.

## Network access

Lookups run inside QQ Music only for names and words that are not in the built-in dictionaries. The name or word (nothing else) is sent to Moegirlpedia, Kotobank, Japanese Wikipedia and Niconico Pedia. Results are cached in QQ Music's private data folder (`qqmusicfurigana_names.tsv`).

Local song matching uses QQ Music's own search API, the same as QQ Music's built-in matching.

When "AI match decisions" is enabled, for songs that the rules cannot decide, the file name, title, artist, album, duration and search result list are sent to the AI API **you configured**, without going through any other server. During automatic provider detection, if the provider cannot be identified from the key's format, the key is sent to the APIs of the providers listed above at the same time to test which one accepts it; if you prefer not to do this, specify the provider manually. The API key is stored in the module's settings file so QQ Music can read it, which means other apps in a rooted environment could theoretically read it as well — do not use a key with a high credit limit.

The update check calls GitHub's public API (`api.github.com`) to get the latest version number. Nothing else is sent. You can turn it off in settings.

## Limitations

- Readings are a best effort. Without romaji lyrics, unusual readings (ateji, song-specific readings) can't be detected.
- Auto matching relies only on title, artist and duration, so individual songs may still be matched incorrectly; you can pick a different match in the matching panel.
- The module hooks QQ Music's internal classes, so a QQ Music update may break it.

## Building

JDK 17+ and the Android SDK are required. Run `gradle assembleRelease`. If no signing config is found, the build is signed with the debug key.

## Credits & licenses

- [Kuromoji](https://github.com/atilika/kuromoji): Apache License 2.0
- [UniDic](https://clrd.ninjal.ac.jp/unidic/): BSD / GPL / LGPL (used here under the GPL)
- The built-in name list is derived from Japanese Wikipedia (CC BY-SA 4.0).

This project is released under the [GPL-3.0](https://github.com/GXGLoveYoimiya/ReQQMusic/blob/main/LICENSE). It is not affiliated with Tencent or QQ Music.
