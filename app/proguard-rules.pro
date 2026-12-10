# 挂钩入口由 LSPosed 按 assets/xposed_init 里的类名加载，全部保留、不改名
-keep class com.gxgloveyoimiya.qqmusicfurigana.** { *; }
# Kuromoji 按自身类的位置读取词典资源，保留不改名
-keep class com.atilika.kuromoji.** { *; }
-dontwarn de.robv.android.xposed.**
