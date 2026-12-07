package com.wangzan101.mika.settings.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wangzan101.mika.R
import com.wangzan101.mika.core.learn.replay.Route
import com.wangzan101.mika.core.learn.replay.RouteImport
import com.wangzan101.mika.i18n.tr
import com.wangzan101.mika.i18n.trPlural
import com.wangzan101.mika.task.ConfirmationNotifier
import com.wangzan101.mika.ui.components.BarIconButton
import com.wangzan101.mika.ui.components.GroupCard
import com.wangzan101.mika.ui.components.GroupLabel
import com.wangzan101.mika.ui.components.ListRow
import com.wangzan101.mika.ui.components.MikaDialog
import com.wangzan101.mika.ui.components.PageScaffold
import com.wangzan101.mika.ui.components.RowChevron
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.ui.theme.MikaType

/**
 * 设置 › 记住的操作路线:[routes] 为空表示还没读出来。可以全部清除(先确认)、逐条分享出去、
 * 导入别人分享的路线(预览确认后经 [onImport] 收下;第二个参数为真表示覆盖本机同一路线)。
 */
@Composable
fun RoutesScreen(
    routes: List<Route>?,
    onClear: () -> Unit,
    onBack: () -> Unit,
    onImport: (Route, Boolean) -> Unit = { _, _ -> },
) {
    var confirmClear by remember { mutableStateOf(false) }
    var importing by rememberSaveable { mutableStateOf(false) }
    if (importing) {
        RouteImportScreen(routes.orEmpty(), onSave = onImport, onBack = { importing = false })
        return
    }
    val context = LocalContext.current
    val count = routes?.size
    PageScaffold(stringResource(R.string.settings_routes), onBack) {
        GroupCard {
            ListRow(
                MikaIcons.Route, stringResource(R.string.routes_saved),
                if (count == null) stringResource(R.string.loading) else trPlural(R.plurals.routes_count, count), first = true,
            ) {
                if (count != null && count > 0) Text(
                    stringResource(R.string.routes_clear_all), Modifier.clickable { confirmClear = true }.padding(4.dp),
                    style = MikaType.Value, color = MikaTheme.colors.bad,
                )
            }
            ListRow(MikaIcons.Download, stringResource(R.string.routes_import), onClick = { importing = true },
                modifier = Modifier.testTag("routes-import")) { RowChevron() }
        }
        if (!routes.isNullOrEmpty()) {
            GroupLabel(stringResource(R.string.routes_list))
            GroupCard {
                routes.sortedByDescending { it.lastUsedMs }.forEachIndexed { i, r ->
                    val name = RouteImport.displayName(r)
                    ListRow(null, name, routeSubtitle(context, r), first = i == 0, titleMaxLines = 2) {
                        BarIconButton(MikaIcons.Share, stringResource(R.string.routes_share), { shareRoute(context, r) })
                    }
                }
            }
        }
    }
    if (confirmClear) {
        MikaDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.routes_clear_title)) },
            text = { Text(stringResource(R.string.routes_clear_body)) },
            confirmButton = { TextButton({ confirmClear = false; onClear() }) { Text(stringResource(R.string.clear)) } },
            dismissButton = { TextButton({ confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** 列表里一条路线的说明:涉及的 App 和步数。 */
internal fun routeSubtitle(context: Context, r: Route): String =
    (r.packages.map { appName(context, it) } + tr(R.string.routes_step_count, r.steps.size)).joinToString(" · ")

/** App 的显示名;没装时就是包名。 */
internal fun appName(context: Context, pkg: String): String = ConfirmationNotifier.appLabel(context, pkg)

/** 走系统分享发出去:内容是 [RouteImport.export] 的 JSON 文字,对方粘贴或存成文件都能导入。 */
private fun shareRoute(context: Context, r: Route) {
    val name = RouteImport.displayName(r)
    runCatching {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, name)
            .putExtra(Intent.EXTRA_TEXT, RouteImport.export(r).encode())
        context.startActivity(Intent.createChooser(send, tr(R.string.routes_share)))
    }.onFailure { Toast.makeText(context, tr(R.string.routes_share_failed), Toast.LENGTH_SHORT).show() }
}
