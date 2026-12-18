package com.gxgloveyoimiya.reqqmusic

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import kotlin.math.abs
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Layers
import top.yukonga.miuix.kmp.icon.extended.Hide
import top.yukonga.miuix.kmp.icon.extended.Import
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Alarm
import top.yukonga.miuix.kmp.icon.extended.Community
import top.yukonga.miuix.kmp.icon.extended.Favorites
import top.yukonga.miuix.kmp.icon.extended.Contacts
import top.yukonga.miuix.kmp.icon.extended.Home
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Link
import top.yukonga.miuix.kmp.icon.extended.Notes
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Playlist
import top.yukonga.miuix.kmp.icon.extended.Report
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.icon.extended.Translate
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.icon.extended.Update
import top.yukonga.miuix.kmp.icon.extended.Merge
import top.yukonga.miuix.kmp.icon.extended.Edit
import top.yukonga.miuix.kmp.icon.extended.Theme
import top.yukonga.miuix.kmp.icon.extended.Pin
import top.yukonga.miuix.kmp.icon.extended.Rename
import top.yukonga.miuix.kmp.icon.extended.HorizontalSplit
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.ColorPicker
import androidx.compose.ui.graphics.toArgb
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import androidx.compose.foundation.layout.RowScope
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** 模块设置页（桌面图标或 LSPosed 模块列表里打开）：MIUIX 风格，悬浮底栏分 主页 / 功能 / 关于 三页。 */
class SettingsActivity : LocalizedActivity() {

    companion object {
        const val PREFS = "settings"
        const val KEY_CHECK_UPDATE = "check_update"
        const val KEY_FURIGANA = "furigana"
        const val KEY_MATCH_GUARD = "match_guard"
        const val KEY_MATCH_MANUAL = "match_manual"
        const val KEY_MATCH_ALL = "match_all"
        const val KEY_TAG_FIX = "tag_fix"
        const val KEY_IMPORT_FIX = "import_fix"
        const val KEY_MATCH_MODULE = "match_module"
        const val KEY_AI_MATCH = "ai_match"
        const val KEY_AI_URL = "ai_url"
        const val KEY_AI_KEY = "ai_key"
        const val KEY_AI_MODEL = "ai_model"
        const val KEY_AI_PROVIDER = "ai_provider"
        const val KEY_AI_PROVIDER_MODE = "ai_provider_mode"
        const val DEFAULT_AI_URL = "https://api.openai.com/v1"
        const val KEY_CHORUS_MARK = "chorus_mark"
        const val KEY_LYRIC_TITLE = "lyric_title"
        const val KEY_LYRIC_TITLE_RUBY = "lyric_title_ruby"
        const val KEY_LYRIC_TITLE_SPLIT = "lyric_title_split"
        const val KEY_CHORUS_CUSTOM = "chorus_custom"
        const val KEY_CHORUS_COLOR = "chorus_color"
        /** 自定义副歌标记的默认颜色：半透明灰（AARRGGBB），设置页和 Hook 共用 */
        const val DEFAULT_CHORUS_COLOR = 0x75757575
        const val KEY_FLOATING_NAV = "floating_nav"
        const val KEY_NAV_BLUR = "nav_blur"
        const val QQMUSIC = "com.tencent.qqmusic"
        /** 适配并实测过的 QQ音乐 版本（模块依赖它的内部类，版本差太多可能失效；各版改了名的内部名见 Q.java） */
        val TESTED_QQMUSIC = listOf("21.0.7.8")
        const val REPO = "https://github.com/GXGLoveYoimiya/ReQQMusic"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val controller = remember { ThemeController(ColorSchemeMode.System) }
            MiuixTheme(controller = controller) { App() }
        }
    }
}

/**
 * QQ音乐 进程要通过 XSharedPreferences 读这份设置，所以要全局可读。
 * 只有模块在 LSPosed 里启用后系统才允许，所以能否打开也顺便说明模块有没有启用。
 */
@Suppress("DEPRECATION")
private fun openPrefs(c: Context): Pair<SharedPreferences, Boolean> = try {
    c.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_WORLD_READABLE) to true
} catch (e: SecurityException) {
    c.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_PRIVATE) to false
}

private fun qqVersion(context: Context): String? = try {
    context.packageManager.getPackageInfo(SettingsActivity.QQMUSIC, 0).versionName
} catch (e: PackageManager.NameNotFoundException) {
    null
}

private fun openQQ(context: Context) {
    runCatching { context.startActivity(context.packageManager.getLaunchIntentForPackage(SettingsActivity.QQMUSIC)) }
}

private fun openUrl(context: Context, url: String) {
    // 没有浏览器时 startActivity 会抛异常，不让设置页闪退
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

/** 功能页的开关（键、默认值），主页的“已开启功能”按它计数。 */
private val FEATURES = listOf(
    SettingsActivity.KEY_FURIGANA to true,
    SettingsActivity.KEY_MATCH_GUARD to false,
    SettingsActivity.KEY_MATCH_MANUAL to false,
    SettingsActivity.KEY_MATCH_ALL to false,
    SettingsActivity.KEY_TAG_FIX to false,
    SettingsActivity.KEY_IMPORT_FIX to false,
    SettingsActivity.KEY_MATCH_MODULE to false,
    SettingsActivity.KEY_AI_MATCH to false,
    SettingsActivity.KEY_CHORUS_MARK to false,
    SettingsActivity.KEY_LYRIC_TITLE to false,
    SettingsActivity.KEY_LYRIC_TITLE_RUBY to false,
    SettingsActivity.KEY_LYRIC_TITLE_SPLIT to false,
)

private fun countEnabled(prefs: SharedPreferences): Int {
    val lyricTitleOn = prefs.getBoolean(SettingsActivity.KEY_LYRIC_TITLE, false)
    return FEATURES.count { (k, d) ->
        if ((k == SettingsActivity.KEY_LYRIC_TITLE_RUBY || k == SettingsActivity.KEY_LYRIC_TITLE_SPLIT) && !lyricTitleOn) false
        else prefs.getBoolean(k, d)
    }
}

private sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class Latest(val version: String) : UpdateState
    data class Available(val version: String, val url: String, val notes: String) : UpdateState
    data object Failed : UpdateState
}

private val Green = Color(0xFF36D167)

@Composable
private fun App() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (prefs, active) = remember { openPrefs(context) }
    val enabledCount = remember { mutableIntStateOf(countEnabled(prefs)) }
    val pager = rememberPagerState(pageCount = { 3 })
    val labels = listOf(
        stringResource(R.string.nav_home),
        stringResource(R.string.nav_features),
        stringResource(R.string.nav_settings),
    )
    val icons = listOf(MiuixIcons.Regular.Home, MiuixIcons.Regular.Tune, MiuixIcons.Regular.Settings)

    val backdrop = rememberLayerBackdrop()
    var floating by remember { mutableStateOf(prefs.getBoolean(SettingsActivity.KEY_FLOATING_NAV, false)) }
    var blur by remember { mutableStateOf(prefs.getBoolean(SettingsActivity.KEY_NAV_BLUR, false)) }
    val useBlur = floating && blur && Build.VERSION.SDK_INT >= 33 // Android 12 不做模糊
    // 切页动画缩短：默认的弹簧动画太拖沓
    val go = { i: Int -> scope.launch { pager.animateScrollToPage(i, animationSpec = spring(dampingRatio = 1f, stiffness = 900f)) }; Unit }

    Scaffold(
        bottomBar = {
            if (floating) {
                GlassNavigationBar(
                    items = labels.mapIndexed { i, t -> GlassNavigationItem(icon = icons[i], label = t) },
                    selectedIndex = pager.targetPage,
                    onSelect = { go(it) },
                    backdrop = if (useBlur) backdrop else null, // 不模糊时用卡片底色填充
                    // 选中项用主题色，选中块是淡主题色
                    selectedColor = MiuixTheme.colorScheme.primary,
                    indicatorColor = MiuixTheme.colorScheme.primary.copy(alpha = 0.12f),
                    indicatorPressedColor = MiuixTheme.colorScheme.primary.copy(alpha = 0.2f),
                    // 尺寸照 SukiSU：每个按钮约 83dp 宽、栏高 64dp；三个按钮所以整栏收窄，离底部稍远
                    modifier = Modifier.padding(start = 72.dp, end = 72.dp, bottom = 8.dp),
                    height = 64.dp,
                )
            } else {
                NavigationBar {
                    labels.forEachIndexed { i, t ->
                        NavigationBarItem(selected = pager.targetPage == i, onClick = { go(i) }, icon = icons[i], label = t)
                    }
                }
            }
        },
    ) { outer ->
        val bottom = outer.calculateBottomPadding()
        // 方向锁（和系统 ViewPager 一样的规则）：一次手势先看手指主要往哪个方向走，
        // 横向为主就只翻页、列表不动；纵向为主就只滚列表、不翻页；直到松手才解除。
        val slop = LocalViewConfiguration.current.touchSlop
        HorizontalPager(
            state = pager,
            modifier = Modifier
                .fillMaxSize()
                .then(if (useBlur) Modifier.layerBackdrop(backdrop) else Modifier)
                .pointerInput(slop) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        gestureAxis.intValue = AXIS_NONE
                        var total = Offset.Zero
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            if (gestureAxis.intValue == AXIS_NONE) {
                                total += c.position - c.previousPosition
                                // 在系统判定拖动（slop）之前就先定方向
                                if (total.getDistance() > slop * 0.5f) {
                                    gestureAxis.intValue = if (abs(total.x) > abs(total.y)) AXIS_H else AXIS_V
                                }
                            }
                        }
                        gestureAxis.intValue = AXIS_NONE
                    }
                },
            beyondViewportPageCount = 2,
            userScrollEnabled = gestureAxis.intValue != AXIS_V,
            flingBehavior = PagerDefaults.flingBehavior(
                state = pager,
                snapAnimationSpec = spring(dampingRatio = 1f, stiffness = 900f),
            ),
        ) { page ->
            when (page) {
                0 -> HomePage(active, enabledCount.intValue, go, bottom)
                1 -> FeaturesPage(labels[1], prefs, enabledCount, bottom)
                else -> SettingsPage(labels[2], prefs, floating, { floating = it }, blur, { blur = it }, bottom)
            }
        }
    }
}

// 当前手势被锁定的方向
private const val AXIS_NONE = 0
private const val AXIS_H = 1
private const val AXIS_V = 2
private val gestureAxis = mutableIntStateOf(AXIS_NONE)

/** 一页：MIUI 大标题（上滑收起）+ 可回弹的列表。 */
@Composable
private fun Page(title: String, bottom: Dp, actions: @Composable RowScope.() -> Unit = {}, content: LazyListScope.() -> Unit) {
    val scrollBehavior: ScrollBehavior = MiuixScrollBehavior()
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(title = title, scrollBehavior = scrollBehavior, actions = actions)
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical()
                .scrollEndHaptic()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(bottom = bottom + 12.dp),
            userScrollEnabled = gestureAxis.intValue != AXIS_H,
            overscrollEffect = null,
            content = content,
        )
    }
}

// ---------------------------------------------------------------- 主页

@Composable
private fun HomePage(active: Boolean, enabled: Int, go: (Int) -> Unit, bottom: Dp) {
    val context = LocalContext.current
    val qqVersion = remember { qqVersion(context) }
    val mismatch = qqVersion != null && qqVersion !in SettingsActivity.TESTED_QQMUSIC
    val scope = rememberCoroutineScope()
    var restarting by remember { mutableStateOf(false) }
    var showRestart by remember { mutableStateOf(false) }

    val restartedMsg = stringResource(R.string.settings_restart_done)
    val restartFailedMsg = stringResource(R.string.settings_restart_failed)
    fun restart() {
        if (restarting) return
        restarting = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    // 用 am start 直接打开启动页。不能用 monkey：它会顺带改掉系统的“方向锁定”
                    val launcher = context.packageManager.getLaunchIntentForPackage(SettingsActivity.QQMUSIC)
                        ?.component?.flattenToShortString() ?: "${SettingsActivity.QQMUSIC}/.activity.AppStarterActivity"
                    Runtime.getRuntime().exec(arrayOf("su", "-c",
                        "am force-stop ${SettingsActivity.QQMUSIC} && am start -n $launcher"))
                        .waitFor() == 0
                }.getOrDefault(false)
            }
            restarting = false
            Toast.makeText(context, if (ok) restartedMsg else restartFailedMsg, Toast.LENGTH_SHORT).show()
        }
    }

    // 右上角：重新启动 QQ音乐（改完开关后用），重启中显示转圈
    Page("Re:QQ Music", bottom, actions = {
        if (restarting) Spinner()
        else IconButton(
            onClick = { showRestart = true },
            enabled = qqVersion != null,
            modifier = Modifier.padding(end = 4.dp),
        ) {
            Icon(MiuixIcons.Regular.Refresh, contentDescription = stringResource(R.string.settings_restart),
                tint = MiuixTheme.colorScheme.onBackground)
        }
    }) {
        item { StatusCard(active) }

        // 两张小卡片：已开启的功能数（点了去功能页）、QQ音乐 版本（点了打开 QQ音乐）
        item {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatCard(
                    value = "$enabled",
                    label = stringResource(R.string.stat_features),
                    modifier = Modifier.weight(1f),
                    onClick = { go(1) },
                )
                StatCard(
                    value = qqVersion ?: "—",
                    label = stringResource(if (qqVersion != null) R.string.info_qqmusic else R.string.settings_qqmusic_missing),
                    modifier = Modifier.weight(1f),
                    onClick = { if (qqVersion != null) openQQ(context) },
                )
            }
        }

        // 信息：模块、QQ音乐、适配版本、Android（版本对不上时在卡片里提示）
        item {
            Group {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    InfoRow(stringResource(R.string.info_module), BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")")
                    InfoRow(stringResource(R.string.info_qqmusic), qqVersion ?: stringResource(R.string.settings_qqmusic_missing))
                    InfoRow(stringResource(R.string.info_tested), SettingsActivity.TESTED_QQMUSIC.joinToString(" / "))
                    InfoRow(stringResource(R.string.info_android), Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
                    if (mismatch) Text(
                        stringResource(R.string.settings_qqmusic_mismatch),
                        color = MiuixTheme.colorScheme.error,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    )
                }
            }
        }
    }

    // 重启 QQ音乐会打断正在播放的歌，先确认
    OverlayDialog(
        show = showRestart,
        title = stringResource(R.string.settings_restart),
        summary = stringResource(R.string.settings_restart_confirm),
        onDismissRequest = { showRestart = false },
    ) {
        DialogButtons(
            cancel = stringResource(R.string.common_cancel),
            confirm = stringResource(R.string.common_ok),
            onCancel = { showRestart = false },
            onConfirm = { showRestart = false; restart() },
        )
    }
}

/** 主页顶部状态卡片：浅绿底、大字“工作中”、右下角露出一半的大对号（未启用时是浅红底和叹号）。 */
@Composable
private fun StatusCard(active: Boolean) {
    val dark = isSystemInDarkTheme()
    val accent = if (active) Green else MiuixTheme.colorScheme.error
    val bg = when {
        active && dark -> Color(0xFF1B3A26)
        active -> Color(0xFFDFF8E5)
        dark -> Color(0xFF3F1F1F)
        else -> Color(0xFFFDE4E4)
    }
    Card(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(top = 12.dp, bottom = 12.dp),
        colors = CardDefaults.defaultColors(color = bg),
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(170.dp)) {
            Icon(
                if (active) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = accent,
                modifier = Modifier
                    .size(150.dp)
                    .align(Alignment.BottomEnd)
                    .offset(x = 30.dp, y = 30.dp),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 20.dp, bottom = 18.dp, end = 110.dp),
            ) {
                Text(
                    stringResource(if (active) R.string.status_working else R.string.status_inactive),
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (active) stringResource(R.string.status_version, BuildConfig.VERSION_NAME)
                    else stringResource(R.string.settings_inactive_summary),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 14.sp,
                )
            }
        }
    }
}

@Composable
private fun StatCard(value: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    Card(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Text(value, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.height(6.dp))
            Text(label, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp, maxLines = 1)
        }
    }
}

/** 信息行：名称在上，值在下。 */
@Composable
private fun InfoRow(label: String, value: String) {
    BasicComponent(title = label, summary = value)
}

// ---------------------------------------------------------------- 功能

@Composable
private fun FeaturesPage(title: String, prefs: SharedPreferences, enabledCount: MutableIntState, bottom: Dp) {
    val context = LocalContext.current
    val onChange = { enabledCount.intValue = countEnabled(prefs) }

    Page(title, bottom) {
        item {
            SmallTitle(stringResource(R.string.settings_section_lyrics))
            Group {
                PrefSwitch(prefs, SettingsActivity.KEY_FURIGANA, true, MiuixIcons.Regular.Notes,
                    R.string.pref_furigana, R.string.pref_furigana_summary, onChange)
                var lyricTitle by remember { mutableStateOf(prefs.getBoolean(SettingsActivity.KEY_LYRIC_TITLE, false)) }
                SwitchPreference(
                    title = stringResource(R.string.pref_lyric_title),
                    summary = stringResource(R.string.pref_lyric_title_summary),
                    startAction = { RowIcon(MiuixIcons.Regular.Play) },
                    checked = lyricTitle,
                    onCheckedChange = { v ->
                        lyricTitle = v
                        prefs.edit().putBoolean(SettingsActivity.KEY_LYRIC_TITLE, v).commit()
                        onChange()
                    },
                )
                // 只有开启“在播放控件中显示歌词”时，才显示它的两个附属开关
                if (lyricTitle) {
                    PrefSwitch(prefs, SettingsActivity.KEY_LYRIC_TITLE_RUBY, false, MiuixIcons.Regular.Edit,
                        R.string.pref_lyric_title_ruby, R.string.pref_lyric_title_ruby_summary, onChange)
                    PrefSwitch(prefs, SettingsActivity.KEY_LYRIC_TITLE_SPLIT, false, MiuixIcons.Regular.HorizontalSplit,
                        R.string.pref_lyric_title_split, R.string.pref_lyric_title_split_summary, onChange)
                }
            }
        }
        item {
            SmallTitle(stringResource(R.string.settings_section_player))
            Group { ChorusPrefs(prefs, onChange) }
        }
        item {
            SmallTitle(stringResource(R.string.settings_section_files))
            Group {
                PrefSwitch(prefs, SettingsActivity.KEY_TAG_FIX, false, MiuixIcons.Regular.Rename,
                    R.string.pref_tag_fix, R.string.pref_tag_fix_summary, onChange)
                PrefSwitch(prefs, SettingsActivity.KEY_IMPORT_FIX, false, MiuixIcons.Regular.Import,
                    R.string.pref_import_fix, R.string.pref_import_fix_summary, onChange)
            }
        }
        item {
            SmallTitle(stringResource(R.string.settings_section_match))
            Group {
                MatchModePrefs(prefs, onChange)
                PrefSwitch(prefs, SettingsActivity.KEY_MATCH_ALL, false, MiuixIcons.Regular.Playlist,
                    R.string.pref_match_all, R.string.pref_match_all_summary, onChange)
                PrefSwitch(prefs, SettingsActivity.KEY_MATCH_MANUAL, false, MiuixIcons.Regular.Search,
                    R.string.pref_match_manual, R.string.pref_match_manual_summary, onChange)
            }
        }
    }

}

// ---------------------------------------------------------------- 设置

@Composable
private fun SettingsPage(
    title: String, prefs: SharedPreferences,
    floating: Boolean, setFloating: (Boolean) -> Unit,
    blur: Boolean, setBlur: (Boolean) -> Unit,
    bottom: Dp,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }
    var showNotes by remember { mutableStateOf(false) }
    val icon = remember {
        context.packageManager.getApplicationIcon(context.packageName).toBitmap(256, 256).asImageBitmap()
    }

    fun checkNow() {
        if (update == UpdateState.Checking) return
        update = UpdateState.Checking
        scope.launch {
            update = withContext(Dispatchers.IO) {
                runCatching { UpdateCheck.fetchLatest() }.fold(
                    onSuccess = { r ->
                        if (UpdateCheck.compare(r[0], BuildConfig.VERSION_NAME) > 0)
                            UpdateState.Available(r[0], r[1], UpdateCheck.notes(r[2], context.resources.configuration.locales[0]))
                        else UpdateState.Latest(r[0])
                    },
                    onFailure = { UpdateState.Failed },
                )
            }
            if (update is UpdateState.Available) showNotes = true
        }
    }

    Page(title, bottom) {
        item {
            SmallTitle(stringResource(R.string.settings_section_general))
            Group {
                val options = listOf(stringResource(R.string.lang_system)) + AppLanguage.NATIVE_NAMES
                var lang by remember { mutableStateOf(AppLanguage.current(context)) }
                OverlayDropdownPreference(
                    title = stringResource(R.string.lang_dialog_title),
                    summary = stringResource(R.string.lang_summary),
                    startAction = { RowIcon(MiuixIcons.Regular.Translate) },
                    items = options,
                    selectedIndex = lang,
                    onSelectedIndexChange = { i ->
                        if (i != lang) {
                            lang = i
                            val activity = context as? Activity
                            activity?.window?.decorView?.post { AppLanguage.set(activity, i) }
                        }
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.pref_floating_nav),
                    summary = stringResource(R.string.pref_floating_nav_summary),
                    startAction = { RowIcon(MiuixIcons.Regular.Layers) },
                    checked = floating,
                    onCheckedChange = { v ->
                        setFloating(v)
                        prefs.edit().putBoolean(SettingsActivity.KEY_FLOATING_NAV, v).apply()
                    },
                )
                // 只有开着悬浮底栏时才有“模糊”可选
                if (floating) SwitchPreference(
                    title = stringResource(R.string.pref_nav_blur),
                    summary = stringResource(R.string.pref_nav_blur_summary),
                    startAction = { RowIcon(MiuixIcons.Regular.Hide) },
                    checked = blur,
                    onCheckedChange = { v ->
                        setBlur(v)
                        prefs.edit().putBoolean(SettingsActivity.KEY_NAV_BLUR, v).apply()
                    },
                )
            }
        }

        item {
            SmallTitle(stringResource(R.string.settings_section_update))
            Group {
                PrefSwitch(prefs, SettingsActivity.KEY_CHECK_UPDATE, true, MiuixIcons.Regular.Alarm,
                    R.string.settings_check_update, R.string.settings_check_update_summary)
                val u = update
                ArrowPreference(
                    title = if (u is UpdateState.Available) stringResource(R.string.settings_new_version, u.version)
                    else stringResource(R.string.settings_check_now),
                    summary = when (u) {
                        UpdateState.Idle -> stringResource(R.string.settings_version, BuildConfig.VERSION_NAME)
                        UpdateState.Checking -> stringResource(R.string.settings_checking)
                        is UpdateState.Latest -> stringResource(R.string.settings_up_to_date, BuildConfig.VERSION_NAME)
                        is UpdateState.Available -> stringResource(R.string.settings_tap_to_download, BuildConfig.VERSION_NAME)
                        UpdateState.Failed -> stringResource(R.string.settings_check_failed)
                    },
                    startAction = { RowIcon(MiuixIcons.Regular.Update) },
                    enabled = u != UpdateState.Checking,
                    endActions = { if (u == UpdateState.Checking) Spinner() },
                    onClick = { if (u is UpdateState.Available) showNotes = true else checkNow() },
                )
            }
        }

        item {
            SmallTitle(stringResource(R.string.settings_section_about))
            Group {
                BasicComponent(
                    title = "Re:QQ Music",
                    summary = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                    startAction = {
                        Image(icon, contentDescription = null,
                            modifier = Modifier.padding(end = 16.dp).size(40.dp).clip(RoundedCornerShape(10.dp)))
                    },
                )
                listOf(
                    Triple(MiuixIcons.Regular.Link, R.string.settings_project, SettingsActivity.REPO),
                    Triple(MiuixIcons.Regular.Report, R.string.settings_issues, SettingsActivity.REPO + "/issues"),
                    Triple(MiuixIcons.Regular.Contacts, R.string.settings_author, "https://github.com/GXGLoveYoimiya"),
                    Triple(MiuixIcons.Regular.Community, R.string.settings_blog, "https://gxgloveyoimiya.github.io"),
                    Triple(MiuixIcons.Regular.Favorites, R.string.settings_donate, "https://gxgloveyoimiya.github.io/donate"),
                ).forEach { (ic, label, url) ->
                    ArrowPreference(
                        title = stringResource(label),
                        summary = url.removePrefix("https://"),
                        startAction = { RowIcon(ic) },
                        onClick = { openUrl(context, url) },
                    )
                }
                BasicComponent(
                    title = stringResource(R.string.settings_license),
                    summary = stringResource(R.string.settings_license_gpl3),
                    startAction = { RowIcon(MiuixIcons.Regular.Info) },
                )
            }
        }
    }

    val avail = update as? UpdateState.Available
    OverlayDialog(
        show = showNotes && avail != null,
        title = avail?.let { stringResource(R.string.update_title, it.version) },
        onDismissRequest = { showNotes = false },
    ) {
        if (avail != null) {
            Text(
                listOf(stringResource(R.string.update_text, BuildConfig.VERSION_NAME), avail.notes)
                    .filter { it.isNotEmpty() }.joinToString("\n\n"),
                color = MiuixTheme.colorScheme.onSurfaceSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
            )
            Spacer(Modifier.height(24.dp))
            DialogButtons(
                cancel = stringResource(R.string.update_later),
                confirm = stringResource(R.string.update_download),
                onCancel = { showNotes = false },
                onConfirm = { showNotes = false; openUrl(context, avail.url) },
            )
        }
    }
}

// ---------------------------------------------------------------- 公共组件

/** 一组设置项：MIUI 风格的圆角卡片，组与组之间留出间距。 */
@Composable
private fun Group(top: Dp = 0.dp, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(top = top, bottom = 12.dp),
    ) { content() }
}

/** 行首图标（SukiSU 设置页那种黑色实心图标）。 */
@Composable
private fun RowIcon(v: ImageVector) {
    Icon(
        v,
        contentDescription = null,
        tint = MiuixTheme.colorScheme.onBackground,
        modifier = Modifier.padding(end = 16.dp).size(24.dp),
    )
}

/** 开关设置：点整行或开关都能切换，改完立即写入（QQ音乐 重启后生效）。 */
@Composable
private fun PrefSwitch(
    prefs: SharedPreferences, key: String, def: Boolean, icon: ImageVector,
    title: Int, summary: Int, onChange: () -> Unit = {},
) = PrefSwitch(prefs, key, def, { RowIcon(icon) }, title, summary, onChange)

@Composable
private fun PrefSwitch(
    prefs: SharedPreferences, key: String, def: Boolean, icon: @Composable () -> Unit,
    title: Int, summary: Int, onChange: () -> Unit = {},
) {
    var on by remember { mutableStateOf(prefs.getBoolean(key, def)) }
    SwitchPreference(
        title = stringResource(title),
        summary = stringResource(summary),
        startAction = icon,
        checked = on,
        onCheckedChange = { v -> on = v; prefs.edit().putBoolean(key, v).commit(); onChange() },
    )
}

/** 颜色代码：不透明时 6 位 RRGGBB，半透明时 8 位 AARRGGBB */
private fun colorCode(c: Int) = if (c ushr 24 == 0xFF) "%06X".format(c and 0xFFFFFF) else "%08X".format(c)

/** 副歌标记：总开关 → 自定义颜色开关 → 颜色（点开取色器）。 */
@Composable
private fun ChorusPrefs(prefs: SharedPreferences, onChange: () -> Unit) {
    var on by remember { mutableStateOf(prefs.getBoolean(SettingsActivity.KEY_CHORUS_MARK, false)) }
    var custom by remember { mutableStateOf(prefs.getBoolean(SettingsActivity.KEY_CHORUS_CUSTOM, false)) }
    var color by remember { mutableIntStateOf(prefs.getInt(SettingsActivity.KEY_CHORUS_COLOR, SettingsActivity.DEFAULT_CHORUS_COLOR)) }
    var picking by remember { mutableStateOf(false) }
    var draft by remember { mutableIntStateOf(color) }
    var hex by remember { mutableStateOf(colorCode(color)) }
    var pickerKey by remember { mutableIntStateOf(0) }
    SwitchPreference(
        title = stringResource(R.string.pref_chorus_mark),
        summary = stringResource(R.string.pref_chorus_mark_summary),
        startAction = { RowIcon(MiuixIcons.Regular.Pin) },
        checked = on,
        onCheckedChange = { v -> on = v; prefs.edit().putBoolean(SettingsActivity.KEY_CHORUS_MARK, v).commit(); onChange() },
    )
    if (on) {
        SwitchPreference(
            title = stringResource(R.string.pref_chorus_custom),
            summary = stringResource(R.string.pref_chorus_custom_summary),
            startAction = { RowIcon(MiuixIcons.Regular.Theme) },
            checked = custom,
            onCheckedChange = { v -> custom = v; prefs.edit().putBoolean(SettingsActivity.KEY_CHORUS_CUSTOM, v).commit() },
        )
        if (custom) ArrowPreference(
            title = stringResource(R.string.pref_chorus_color),
            summary = "#" + colorCode(color),
            startAction = {
                Box(
                    Modifier.padding(end = 16.dp).size(24.dp).clip(RoundedCornerShape(12.dp)).background(Color(color))
                )
            },
            onClick = { draft = color; hex = colorCode(color); picking = true },
        )
    }
    OverlayDialog(
        show = picking,
        title = stringResource(R.string.pref_chorus_color),
        onDismissRequest = { picking = false },
    ) {
        // 输入颜色代码后换个 key 重建取色器，让它显示新颜色
        androidx.compose.runtime.key(pickerKey) {
            ColorPicker(
                color = Color(draft),
                onColorChanged = { c ->
                    draft = c.toArgb()
                    hex = colorCode(draft)
                },
            )
        }
        Spacer(Modifier.height(16.dp))
        TextField(
            value = hex,
            onValueChange = { t ->
                hex = t.trim().removePrefix("#").filter { it.isLetterOrDigit() }.take(8).uppercase()
                val v = hex.toLongOrNull(16)
                if (v != null && (hex.length == 6 || hex.length == 8)) {
                    // 6 位按不透明处理，8 位的前两位是透明度
                    draft = if (hex.length == 6) v.toInt() or 0xFF000000.toInt() else v.toInt()
                    pickerKey++
                }
            },
            label = stringResource(R.string.pref_chorus_color_hex),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        // 例子放在输入框下面：写进输入框提示会折行，和输入的代码叠在一起
        Text(
            stringResource(R.string.pref_chorus_color_hex_hint),
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(start = 16.dp, top = 8.dp),
        )
        Spacer(Modifier.height(24.dp))
        DialogButtons(
            cancel = stringResource(R.string.common_cancel),
            confirm = stringResource(R.string.common_ok),
            onCancel = { picking = false },
            onConfirm = {
                color = draft
                prefs.edit().putInt(SettingsActivity.KEY_CHORUS_COLOR, draft).commit()
                picking = false
            },
        )
    }
}

/**
 * 自动匹配方式（三选一，存成两个开关）：
 * 0 QQ音乐 原生 → guard=false module=false；1 QQ音乐 匹配 + 防错 → guard=true；
 * 2 由模块匹配 → module=true（guard 也开着：“还原”后不再自动匹配等修复要用到）。选 2 时下面接 AI 判断。
 */
@Composable
private fun MatchModePrefs(prefs: SharedPreferences, onChange: () -> Unit) {
    fun current() = when {
        prefs.getBoolean(SettingsActivity.KEY_MATCH_MODULE, false) -> 2
        prefs.getBoolean(SettingsActivity.KEY_MATCH_GUARD, false) -> 1
        else -> 0
    }
    var mode by remember { mutableIntStateOf(current()) }
    val names = listOf(
        stringResource(R.string.match_mode_off),
        stringResource(R.string.match_mode_guard),
        stringResource(R.string.match_mode_module),
    )
    val descs = listOf(
        stringResource(R.string.match_mode_off_desc),
        stringResource(R.string.match_mode_guard_desc),
        stringResource(R.string.match_mode_module_desc),
    )
    OverlayDropdownPreference(
        title = stringResource(R.string.pref_match_mode),
        // 选项名放进说明第一行，右侧不显示：日文、英文的选项名很长，放右边会把标题和说明挤成窄条
        summary = names[mode] + "\n" + descs[mode],
        startAction = { RowIcon(MiuixIcons.Regular.Merge) },
        items = names,
        selectedIndex = mode,
        showValue = false,
        onSelectedIndexChange = { i ->
            mode = i
            prefs.edit()
                .putBoolean(SettingsActivity.KEY_MATCH_GUARD, i >= 1)
                .putBoolean(SettingsActivity.KEY_MATCH_MODULE, i == 2)
                .commit()
            onChange()
        },
    )
    if (mode == 2) AiPrefs(prefs, onChange)
}

/**
 * AI 判断匹配：开关 → “AI 接口”（填 API Key → 自动识别服务商 → 选模型）→ 测试连接。
 * 认不出的 Key 才要求填接口地址。
 */
@Composable
private fun AiPrefs(prefs: SharedPreferences, onChange: () -> Unit) {
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(prefs.getBoolean(SettingsActivity.KEY_AI_MATCH, false)) }
    var url by remember { mutableStateOf(prefs.getString(SettingsActivity.KEY_AI_URL, "") ?: "") }
    var key by remember { mutableStateOf(prefs.getString(SettingsActivity.KEY_AI_KEY, "") ?: "") }
    var model by remember { mutableStateOf(prefs.getString(SettingsActivity.KEY_AI_MODEL, "") ?: "") }
    var provider by remember { mutableStateOf(prefs.getString(SettingsActivity.KEY_AI_PROVIDER, "") ?: "") }

    // 设置向导：0 关闭，1 填 Key，2 填地址（认不出时），3 选模型，4 手动填模型名
    var step by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var draftKey by remember { mutableStateOf("") }
    var draftUrl by remember { mutableStateOf("") }
    var draftProvider by remember { mutableStateOf("") }
    var draftRecommend by remember { mutableStateOf("") }
    var draftModel by remember { mutableStateOf("") }
    var models by remember { mutableStateOf(listOf<String>()) }
    var filter by remember { mutableStateOf("") }
    var testResult by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var providerMode by remember { mutableIntStateOf(prefs.getInt(SettingsActivity.KEY_AI_PROVIDER_MODE, 0)) }

    val tDetectFailed = stringResource(R.string.ai_detect_failed)
    val tModelsFailed = stringResource(R.string.ai_models_failed)
    val tCustom = stringResource(R.string.ai_provider_custom)
    val tOk = stringResource(R.string.pref_ai_test_ok)
    val tFail = stringResource(R.string.pref_ai_test_failed)
    val tErrKey = stringResource(R.string.ai_err_key)
    val tErrQuota = stringResource(R.string.ai_err_quota)
    val tErrNotFound = stringResource(R.string.ai_err_not_found)
    val tErrNetwork = stringResource(R.string.ai_err_network)

    fun friendly(t: Throwable): String {
        val m = t.message ?: t.toString()
        return when {
            m.startsWith("HTTP 401") || m.startsWith("HTTP 403") -> tErrKey
            m.startsWith("HTTP 402") || m.startsWith("HTTP 429") -> tErrQuota
            m.startsWith("HTTP 404") -> tErrNotFound
            t is java.io.IOException -> tErrNetwork
            else -> m.take(120)
        }
    }

    fun save() {
        prefs.edit()
            .putString(SettingsActivity.KEY_AI_URL, draftUrl)
            .putString(SettingsActivity.KEY_AI_KEY, draftKey)
            .putString(SettingsActivity.KEY_AI_MODEL, draftModel)
            .putString(SettingsActivity.KEY_AI_PROVIDER, draftProvider)
            .commit()
        url = draftUrl; key = draftKey; model = draftModel; provider = draftProvider
        testResult = ""
        step = 0
        onChange()
    }

    fun showModels(list: List<String>) {
        // 推荐模型排最前
        models = if (draftRecommend.isNotEmpty() && list.contains(draftRecommend))
            listOf(draftRecommend) + list.filter { it != draftRecommend } else list
        filter = ""
        step = if (models.isEmpty()) 4 else 3
    }

    SwitchPreference(
        title = stringResource(R.string.pref_ai_match),
        summary = stringResource(R.string.pref_ai_match_summary),
        startAction = { RowIcon(MiuixIcons.Regular.Community) },
        checked = on,
        onCheckedChange = { v -> on = v; prefs.edit().putBoolean(SettingsActivity.KEY_AI_MATCH, v).commit(); onChange() },
    )
    if (!on) return

    val providerNames = listOf(stringResource(R.string.ai_provider_auto)) +
        AiJudge.PROVIDERS.map { it[0] } + listOf(tCustom)
    OverlayDropdownPreference(
        title = stringResource(R.string.ai_provider),
        summary = stringResource(if (providerMode == 0) R.string.ai_provider_auto_desc else R.string.ai_provider_fixed_desc),
        startAction = { RowIcon(MiuixIcons.Regular.Contacts) },
        items = providerNames,
        selectedIndex = providerMode.coerceIn(0, providerNames.size - 1),
        onSelectedIndexChange = { i ->
            providerMode = i
            prefs.edit().putInt(SettingsActivity.KEY_AI_PROVIDER_MODE, i).commit()
        },
    )
    val configured = key.isNotEmpty() && url.isNotEmpty() && model.isNotEmpty()
    ArrowPreference(
        title = stringResource(R.string.pref_ai_api),
        summary = if (configured) "${provider.ifEmpty { tCustom }} · $model" else stringResource(R.string.pref_ai_api_empty),
        startAction = { RowIcon(MiuixIcons.Regular.Link) },
        onClick = { draftKey = key; error = ""; busy = false; step = 1 },
    )
    if (configured) ArrowPreference(
        title = stringResource(R.string.pref_ai_test),
        summary = testResult.ifEmpty { stringResource(R.string.pref_ai_test_summary) },
        startAction = { RowIcon(MiuixIcons.Regular.Ok) },
        endActions = { if (testing) Spinner() },
        onClick = {
            if (testing) return@ArrowPreference
            testing = true
            testResult = ""
            scope.launch {
                val t0 = System.currentTimeMillis()
                testResult = withContext(Dispatchers.IO) {
                    try {
                        AiJudge.chat(url, key, model, "You are a connectivity check.", "Reply with OK.")
                        tOk.format("%.1f".format((System.currentTimeMillis() - t0) / 1000.0))
                    } catch (t: Throwable) {
                        tFail.format(friendly(t))
                    }
                }
                testing = false
            }
        },
    )

    OverlayDialog(
        show = step != 0,
        title = when (step) {
            1 -> stringResource(R.string.ai_step_key)
            2 -> stringResource(R.string.ai_step_url)
            3 -> stringResource(R.string.ai_step_model, draftProvider.ifEmpty { tCustom })
            else -> stringResource(R.string.ai_step_model_manual)
        },
        onDismissRequest = { if (!busy) step = 0 },
    ) {
        when (step) {
            1 -> {
                Text(stringResource(R.string.ai_step_key_desc), fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Spacer(Modifier.height(12.dp))
                TextField(
                    value = draftKey,
                    onValueChange = { draftKey = it.trim(); error = "" },
                    label = "API Key",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            2 -> {
                Text(stringResource(R.string.ai_step_url_desc), fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Spacer(Modifier.height(12.dp))
                TextField(
                    value = draftUrl,
                    onValueChange = { draftUrl = it.trim(); error = "" },
                    label = "https://…/v1",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            3 -> {
                if (models.size > 8) {
                    TextField(
                        value = filter,
                        onValueChange = { filter = it },
                        label = stringResource(R.string.ai_model_filter),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                }
                val shown = models.filter { filter.isBlank() || it.contains(filter.trim(), ignoreCase = true) }
                val tRec = stringResource(R.string.ai_model_recommended)
                Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    shown.forEach { m ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable { draftModel = m; save() }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(m, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            if (m == draftRecommend) Text(tRec, fontSize = 12.sp, color = MiuixTheme.colorScheme.primary)
                            else if (m == model) Text("✓", fontSize = 14.sp, color = MiuixTheme.colorScheme.primary)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { draftModel = ""; step = 4 }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                    ) {
                        Text(stringResource(R.string.ai_model_manual), fontSize = 15.sp, color = MiuixTheme.colorScheme.primary)
                    }
                }
            }
            else -> {
                TextField(
                    value = draftModel,
                    onValueChange = { draftModel = it.trim() },
                    label = stringResource(R.string.ai_model_name),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (busy || error.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (busy) Spinner()
                Text(
                    if (busy) stringResource(R.string.ai_working) else error,
                    fontSize = 13.sp,
                    color = if (busy) MiuixTheme.colorScheme.onSurfaceVariantSummary else Color(0xFFE5484D),
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        if (step != 3) DialogButtons(
            cancel = stringResource(R.string.common_cancel),
            confirm = stringResource(if (step == 4) R.string.common_ok else R.string.ai_next),
            onCancel = { if (!busy) step = 0 },
            onConfirm = {
                if (busy) return@DialogButtons
                when (step) {
                    1 -> if (draftKey.isNotEmpty() && providerMode > AiJudge.PROVIDERS.size) {
                        // 自定义：直接填地址
                        draftProvider = ""; draftRecommend = ""
                        draftUrl = if (provider.isEmpty()) url else ""
                        error = ""
                        step = 2
                    } else if (draftKey.isNotEmpty() && providerMode > 0) {
                        // 指定了服务商：不识别，直接拉这家的模型列表
                        val p = AiJudge.PROVIDERS[providerMode - 1]
                        draftProvider = p[0]; draftUrl = p[1]; draftRecommend = p[2]
                        busy = true; error = ""
                        scope.launch {
                            val r = withContext(Dispatchers.IO) {
                                try { Result.success(AiJudge.listModels(p[1], draftKey)) } catch (t: Throwable) { Result.failure(t) }
                            }
                            busy = false
                            r.onSuccess { showModels(it) }.onFailure { error = tModelsFailed.format(friendly(it)); step = 4 }
                        }
                    } else if (draftKey.isNotEmpty()) {
                        busy = true; error = ""
                        scope.launch {
                            val d = withContext(Dispatchers.IO) { try { AiJudge.detect(draftKey) } catch (t: Throwable) { null } }
                            busy = false
                            if (d != null) {
                                draftProvider = d.name; draftUrl = d.url; draftRecommend = d.recommend
                                showModels(d.models)
                            } else {
                                draftProvider = ""; draftRecommend = ""
                                draftUrl = if (provider.isEmpty()) url else ""
                                error = tDetectFailed
                                step = 2
                            }
                        }
                    }
                    2 -> if (draftUrl.isNotEmpty()) {
                        busy = true; error = ""
                        scope.launch {
                            val r = withContext(Dispatchers.IO) {
                                try { Result.success(AiJudge.listModels(draftUrl, draftKey)) } catch (t: Throwable) { Result.failure(t) }
                            }
                            busy = false
                            r.onSuccess { showModels(it) }.onFailure { error = tModelsFailed.format(friendly(it)); step = 4 }
                        }
                    }
                    else -> if (draftModel.isNotEmpty()) save()
                }
            },
        ) else DialogButtons(
            cancel = stringResource(R.string.common_cancel),
            confirm = stringResource(R.string.ai_back),
            onCancel = { step = 0 },
            onConfirm = { step = 1 },
        )
    }
}


/** MIUI 对话框底部的两个按钮：左边取消，右边主色确认。 */
@Composable
private fun DialogButtons(cancel: String, confirm: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    Row(horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(text = cancel, onClick = onCancel, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(20.dp))
        TextButton(
            text = confirm,
            onClick = onConfirm,
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.textButtonColorsPrimary(),
        )
    }
}

@Composable
private fun Spinner() {
    Box(modifier = Modifier.padding(end = 8.dp)) {
        InfiniteProgressIndicator(color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}
