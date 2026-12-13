package com.gxgloveyoimiya.qqmusicfurigana

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 模块设置页（桌面图标或 LSPosed 模块列表里打开）。 */
class SettingsActivity : LocalizedActivity() {

    companion object {
        const val PREFS = "settings"
        const val KEY_CHECK_UPDATE = "check_update"
        const val QQMUSIC = "com.tencent.qqmusic"
        /** 适配并测试过的 QQ音乐 版本（模块依赖它的内部类，版本差太多可能失效）。 */
        const val TESTED_QQMUSIC = "20.9.8.8"
        const val REPO = "https://github.com/GXGLoveYoimiya/QQMusicFurigana"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { FuriganaTheme { SettingsScreen() } }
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

@Composable
private fun FuriganaTheme(content: @Composable () -> Unit) {
    val c = LocalContext.current
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c),
        content = content,
    )
}

private sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class Latest(val version: String) : UpdateState
    data class Available(val version: String, val url: String, val notes: String) : UpdateState
    data object Failed : UpdateState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val (prefs, active) = remember { openPrefs(context) }
    var checkOnStart by remember { mutableStateOf(prefs.getBoolean(SettingsActivity.KEY_CHECK_UPDATE, true)) }
    var update by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }
    var restarting by remember { mutableStateOf(false) }
    var langIndex by remember { mutableStateOf(AppLanguage.current(context)) }
    var showLangDialog by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(false) }
    val qqVersion = remember {
        try {
            context.packageManager.getPackageInfo(SettingsActivity.QQMUSIC, 0).versionName
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    fun open(url: String) {
        // 没有浏览器时 startActivity 会抛异常，不让设置页闪退
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    fun say(msg: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }

    val restartedMsg = stringResource(R.string.settings_restart_done)
    val restartFailedMsg = stringResource(R.string.settings_restart_failed)
    fun restart() {
        if (restarting) return
        restarting = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    Runtime.getRuntime().exec(arrayOf("su", "-c",
                        "am force-stop ${SettingsActivity.QQMUSIC} && monkey -p ${SettingsActivity.QQMUSIC} -c android.intent.category.LAUNCHER 1"))
                        .waitFor() == 0
                }.getOrDefault(false)
            }
            restarting = false
            say(if (ok) restartedMsg else restartFailedMsg)
        }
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
        }
    }

    if (showLangDialog) {
        val options = listOf(stringResource(R.string.lang_system)) + AppLanguage.NATIVE_NAMES
        var choice by remember { mutableStateOf(langIndex) }
        AlertDialog(
            onDismissRequest = { showLangDialog = false },
            title = { Text(stringResource(R.string.lang_dialog_title)) },
            text = {
                Column {
                    options.forEachIndexed { i, label ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { choice = i }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = i == choice, onClick = { choice = i })
                            Spacer(Modifier.size(8.dp))
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = choice != langIndex, onClick = {
                    showLangDialog = false
                    langIndex = choice
                    val activity = context as? Activity
                    activity?.window?.decorView?.post { AppLanguage.set(activity, choice) }
                }) { Text(stringResource(R.string.common_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showLangDialog = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    val avail = update as? UpdateState.Available
    if (showNotes && avail != null) {
        AlertDialog(
            onDismissRequest = { showNotes = false },
            title = { Text(stringResource(R.string.update_title, avail.version)) },
            text = {
                Text(
                    listOf(stringResource(R.string.update_text, BuildConfig.VERSION_NAME), avail.notes)
                        .filter { it.isNotEmpty() }.joinToString("\n\n"),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(onClick = { showNotes = false; open(avail.url) }) { Text(stringResource(R.string.update_download)) }
            },
            dismissButton = {
                TextButton(onClick = { showNotes = false }) { Text(stringResource(R.string.update_later)) }
            },
        )
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            // 大标题，但比 Material 默认（152dp）矮，参考 HyperCeiler 的留白
            LargeTopAppBar(
                expandedHeight = 120.dp,
                title = { Text("QQ Music Furigana") },
                actions = {
                    IconButton(onClick = { showLangDialog = true }) {
                        Icon(Icons.Outlined.Translate, contentDescription = stringResource(R.string.lang_dialog_title))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { HeaderCard(active) }

            item {
                SectionCard(stringResource(R.string.settings_section_qqmusic)) {
                    val mismatch = qqVersion != null && qqVersion != SettingsActivity.TESTED_QQMUSIC
                    ListItem(
                        colors = transparentItem(),
                        leadingContent = { RowIcon(Icons.Rounded.MusicNote) },
                        headlineContent = {
                            Text(qqVersion?.let { stringResource(R.string.settings_qqmusic_installed, it) }
                                ?: stringResource(R.string.settings_qqmusic_missing))
                        },
                        supportingContent = {
                            Column {
                                Text(stringResource(R.string.settings_qqmusic_tested, SettingsActivity.TESTED_QQMUSIC))
                                if (mismatch) Text(
                                    stringResource(R.string.settings_qqmusic_mismatch),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        },
                        trailingContent = {
                            if (qqVersion != null) Icon(
                                if (mismatch) Icons.Rounded.Warning else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = if (mismatch) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        },
                    )
                    RowDivider()
                    ListItem(
                        modifier = Modifier.clickable(enabled = qqVersion != null && !restarting) { restart() },
                        colors = transparentItem(),
                        leadingContent = { RowIcon(Icons.Rounded.RestartAlt) },
                        headlineContent = { Text(stringResource(R.string.settings_restart)) },
                        supportingContent = { Text(stringResource(R.string.settings_restart_summary)) },
                        trailingContent = { if (restarting) SmallSpinner() },
                    )
                }
            }

            item {
                SectionCard(stringResource(R.string.settings_section_update)) {
                    ListItem(
                        modifier = Modifier.clickable {
                            checkOnStart = !checkOnStart
                            prefs.edit().putBoolean(SettingsActivity.KEY_CHECK_UPDATE, checkOnStart).apply()
                        },
                        colors = transparentItem(),
                        leadingContent = { RowIcon(Icons.Rounded.NotificationsActive) },
                        headlineContent = { Text(stringResource(R.string.settings_check_update)) },
                        supportingContent = { Text(stringResource(R.string.settings_check_update_summary)) },
                        trailingContent = {
                            Switch(checked = checkOnStart, onCheckedChange = {
                                checkOnStart = it
                                prefs.edit().putBoolean(SettingsActivity.KEY_CHECK_UPDATE, it).apply()
                            })
                        },
                    )
                    RowDivider()
                    val u = update
                    ListItem(
                        modifier = Modifier.clickable(enabled = u != UpdateState.Checking) {
                            if (u is UpdateState.Available) showNotes = true else checkNow()
                        },
                        colors = transparentItem(),
                        leadingContent = {
                            if (u is UpdateState.Available) RowIcon(Icons.Rounded.NewReleases, MaterialTheme.colorScheme.primary)
                            else RowIcon(Icons.Rounded.Sync)
                        },
                        headlineContent = {
                            Text(
                                if (u is UpdateState.Available) stringResource(R.string.settings_new_version, u.version)
                                else stringResource(R.string.settings_check_now),
                                color = if (u is UpdateState.Available) MaterialTheme.colorScheme.primary else Color.Unspecified,
                            )
                        },
                        supportingContent = {
                            Text(
                                when (u) {
                                    UpdateState.Idle -> stringResource(R.string.settings_version, BuildConfig.VERSION_NAME)
                                    UpdateState.Checking -> stringResource(R.string.settings_checking)
                                    is UpdateState.Latest -> stringResource(R.string.settings_up_to_date, BuildConfig.VERSION_NAME)
                                    is UpdateState.Available -> stringResource(R.string.settings_tap_to_download, BuildConfig.VERSION_NAME)
                                    UpdateState.Failed -> stringResource(R.string.settings_check_failed)
                                },
                                color = if (u == UpdateState.Failed) MaterialTheme.colorScheme.error else Color.Unspecified,
                            )
                        },
                        trailingContent = {
                            when (u) {
                                UpdateState.Checking -> SmallSpinner()
                                is UpdateState.Available -> Icon(Icons.AutoMirrored.Rounded.OpenInNew, null)
                                else -> {}
                            }
                        },
                    )
                }
            }

            item {
                SectionCard(stringResource(R.string.settings_section_about)) {
                    val links = listOf(
                        Triple(Icons.Outlined.Code, R.string.settings_project, SettingsActivity.REPO),
                        Triple(Icons.Outlined.BugReport, R.string.settings_issues, SettingsActivity.REPO + "/issues"),
                        Triple(Icons.Outlined.Person, R.string.settings_author, "https://github.com/GXGLoveYoimiya"),
                        Triple(Icons.AutoMirrored.Outlined.Article, R.string.settings_blog, "https://gxgloveyoimiya.github.io"),
                    )
                    links.forEachIndexed { i, (icon, label, url) ->
                        if (i > 0) RowDivider()
                        ListItem(
                            modifier = Modifier.clickable { open(url) },
                            colors = transparentItem(),
                            leadingContent = { RowIcon(icon) },
                            headlineContent = { Text(stringResource(label)) },
                            supportingContent = { Text(url.removePrefix("https://")) },
                            trailingContent = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        )
                    }
                }
            }
        }
    }
}

/** 顶部：图标、名字、版本，和模块在 LSPosed 里是否启用。 */
@Composable
private fun HeaderCard(active: Boolean) {
    val context = LocalContext.current
    val icon = remember {
        context.packageManager.getApplicationIcon(context.packageName).toBitmap(192, 192).asImageBitmap()
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(icon, contentDescription = null, modifier = Modifier.size(56.dp).clip(CircleShape))
            Spacer(Modifier.size(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(if (active) R.string.settings_active else R.string.settings_inactive),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(if (active) R.string.settings_active_summary else R.string.settings_inactive_summary),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(4.dp))
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)) {
                    Text(
                        stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            content()
        }
    }
}

@Composable
private fun transparentItem() = ListItemDefaults.colors(containerColor = Color.Transparent)

@Composable
private fun RowIcon(v: ImageVector, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Icon(v, contentDescription = null, tint = tint)
}

@Composable
private fun SmallSpinner() {
    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
}

@Composable
private fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    )
}
