<img src="icon.png" width="96" alt="">

# QQ Music Furigana

[简体中文](README.md) · **日本語** · [English](README.en.md)

QQ音楽の日本語歌詞の漢字にふりがなを付ける LSPosed モジュールです。

## 機能

- 歌詞画面、カバー画面の一行歌詞、下部のミニプレーヤーにふりがなを表示します。ふりがなは常に対応する漢字の真上の中央に置かれ、歌詞の色・カラオケのハイライト・縁取りにも合わせて表示されます。
- Kuromoji と UniDic 辞書で文脈に応じて単語を分割し、読みを決めます。
- ローマ字歌詞がある曲では、ローマ字に合わせて読みを補正します。運命（さだめ）や本気（マジ）のような、歌ならではの読みも反映されます。
- 歌手・声優・作詞作曲者・バンドなどの人名は内蔵リストで読みを付けます。リストにない名前はネットで調べ、結果を保存します。
- 全角数字は数値と後ろの助数詞に合わせて読みます（１００回 ひゃっかい、４月 しがつ、２０日 はつか）。
- 中国語の歌詞や中国語訳にはふりがなを付けません。

## 動作環境

- Android 12 以降、root 化済みで LSPosed（または互換の Xposed フレームワーク）導入済み
- QQ音楽（20.9.8.8 で動作確認）
- 実機での動作確認は Xiaomi 15 Pro のみです。他の端末でも動作するはずですが、問題があれば [Issues](https://github.com/GXGLoveYoimiya/QQMusicFurigana/issues) でお知らせください。

## インストール

1. [Releases](https://github.com/GXGLoveYoimiya/QQMusicFurigana/releases) から APK をダウンロードしてインストールします。
2. LSPosed でモジュールを有効にします。スコープは QQ音楽（`com.tencent.qqmusic`）で、自動で選択されます。
3. QQ音楽を強制停止してから、もう一度開きます。

設定画面はありません。

## 通信について

内蔵辞書にない人名や語句があった場合に限り、QQ音楽のプロセス内で検索します。送信するのはその名前や語句だけで、萌娘百科、コトバンク、日本語版ウィキペディア、ニコニコ大百科の順に調べます。結果は QQ音楽のアプリ専用フォルダ（`qqmusicfurigana_names.tsv`）に保存されます。

## 制限事項

- 読みはできる限り正確にしていますが、完全ではありません。ローマ字歌詞がない場合、当て字や歌独自の読みは判別できません。
- QQ音楽の内部クラスにフックしているため、QQ音楽のアップデートで動かなくなることがあります。

## ビルド

JDK 17 以降と Android SDK が必要です。`gradle assembleRelease` を実行してください。署名設定が見つからない場合は debug 鍵で署名されます。

## クレジットとライセンス

- [Kuromoji](https://github.com/atilika/kuromoji)：Apache License 2.0
- [UniDic](https://clrd.ninjal.ac.jp/unidic/)：BSD / GPL / LGPL（本プロジェクトでは GPL として使用）
- 内蔵の人名リストは日本語版ウィキペディアから作成（CC BY-SA 4.0）

本プロジェクトは [GPL-3.0](https://github.com/GXGLoveYoimiya/QQMusicFurigana/blob/main/LICENSE) で公開しています。Tencent および QQ音楽とは関係ありません。
