package com.wangzan101.mika.mcp.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.mika.R
import com.wangzan101.mika.core.remote.OAuthClientInfo
import com.wangzan101.mika.core.remote.RelayState
import com.wangzan101.mika.core.remote.TailscaleNode
import com.wangzan101.mika.mcp.McpRuntime
import com.wangzan101.mika.mcp.McpServerState
import com.wangzan101.mika.ui.components.ButtonKind
import com.wangzan101.mika.ui.components.ButtonSize
import com.wangzan101.mika.ui.components.FooterNote
import com.wangzan101.mika.ui.components.GroupCard
import com.wangzan101.mika.ui.components.GroupLabel
import com.wangzan101.mika.ui.components.ListRow
import com.wangzan101.mika.ui.components.MikaButton
import com.wangzan101.mika.ui.components.MikaDialog
import com.wangzan101.mika.ui.components.MikaSwitch
import com.wangzan101.mika.ui.components.RowActions
import com.wangzan101.mika.ui.components.RowChevron
import com.wangzan101.mika.ui.components.RowValue
import com.wangzan101.mika.ui.components.TileTone
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.ui.theme.MikaType

/*
 * 「连接 AI」各页。别的 AI 都经 MCP 连 Mika,路默认是远程连接(Tailscale),别的路(USB、Wi-Fi、自建网关)收在「其他连接方式」。
 * 一层一页:主页只说能不能连、地址是什么,下面「已接入的 AI」「接一个新的 AI」「其他连接方式」各一行。
 * 这里只是展示和用户动作回调,连法、鉴权都在 McpRuntime,页面不碰。
 */

/** 页内的几页;主页之外都从主页点进去,返回一层一层回来。 */
internal enum class ConnectPage { Home, Remote, Ais, Conversations, Add, Other, Gateway, Cli }

/** 一份只读的页面快照。 */
internal data class ConnectAiUi(
    val server: McpServerState,
    val usb: Boolean,
    val wifi: Boolean,
    val port: Int,
    val addresses: List<String> = emptyList(),
    val token: String? = null,
    /** 远程用 Tailscale(这台手机带了它、没改用自建网关);否则远程是自建网关。 */
    val tailscaleMode: Boolean = true,
    /** 点过「登录 Tailscale」、还没退出。 */
    val tailscaleOn: Boolean = false,
    val tailscale: TailscaleNode.State = TailscaleNode.State.Off,
    val relayPaired: Boolean = false,
    val relayEnabled: Boolean = false,
    val relayState: RelayState = RelayState.Off,
    /** 远程的公网地址(不带结尾斜杠),还没有时为空。 */
    val publicBase: String? = null,
    /** 经授权接入的 AI(网页版 AI 走授权码那一路)。 */
    val clients: List<OAuthClientInfo> = emptyList(),
    val code: String = "",
    /** 「别的 AI 的对话」有几段。 */
    val conversations: Int = 0,
    /** 「发一段话」复制的那段说明。 */
    val prompt: String = "",
) {
    val remoteOn: Boolean get() = if (tailscaleMode) tailscaleOn else relayPaired && relayEnabled
    val remoteReady: Boolean get() = remoteOn && (if (tailscaleMode) tailscale is TailscaleNode.State.Ready else relayState == RelayState.Online)
    /** 远程就绪时别的 AI 连的地址。 */
    val remoteMcp: String? get() = publicBase?.takeIf { remoteReady }?.let { it.trimEnd('/') + "/mcp" }
    val local: Boolean get() = usb || wifi
    private val localFailure: String? get() = (server as? McpServerState.Failed)?.message?.takeIf { local }
    /** 只在身边时的地址:USB 是本机回环(电脑上 adb forward 过来),Wi-Fi 是第一个本机地址。 */
    val localMcp: String? get() = when {
        wifi -> addresses.firstOrNull()?.let { McpRuntime.url(it, port) }
        usb -> McpRuntime.url("127.0.0.1", port)
        else -> null
    }
    /** 「填配置」用的地址:远程就绪用远程,否则开了 Wi-Fi 用本机地址;USB 要先在电脑上转端口,不给。 */
    val configUrl: String? get() = remoteMcp ?: if (wifi) addresses.firstOrNull()?.let { McpRuntime.url(it, port) } else null

    /** 主页顶上那张卡说什么。 */
    val hero: ConnectHero get() {
        val ts = tailscale
        return when {
            remoteReady -> ConnectHero.Ready(remoteMcp!!, (ts as? TailscaleNode.State.Ready)?.user.takeIf { tailscaleMode })
            remoteOn && tailscaleMode -> when (ts) {
                is TailscaleNode.State.Login -> ConnectHero.Login(ts.url)
                is TailscaleNode.State.Funnel -> ConnectHero.Funnel(ts.user, ts.url)
                is TailscaleNode.State.Failed -> ConnectHero.TailscaleFailed
                else -> ConnectHero.Starting
            }
            remoteOn -> ConnectHero.Gateway(relayState)
            localFailure != null -> ConnectHero.LocalFailed(localFailure!!)
            local -> ConnectHero.Local(localMcp.takeIf { server is McpServerState.Listening })
            else -> ConnectHero.Off
        }
    }
}

internal sealed interface ConnectHero {
    /** 远程就绪;[user] 是 Tailscale 账号(用自建网关时为空)。 */
    data class Ready(val address: String, val user: String?) : ConnectHero
    data object Starting : ConnectHero
    data class Login(val url: String) : ConnectHero
    data class Funnel(val user: String, val url: String) : ConnectHero
    data object TailscaleFailed : ConnectHero
    /** 用自建网关、开着但还没连上。 */
    data class Gateway(val state: RelayState) : ConnectHero
    /** 远程没开,只开了 USB 或 Wi-Fi;地址为空时还在开。 */
    data class Local(val address: String?) : ConnectHero
    data class LocalFailed(val message: String) : ConnectHero
    data object Off : ConnectHero
}

/** 页面上的用户动作。 */
internal class ConnectActions(
    val go: (ConnectPage) -> Unit = {},
    val home: () -> Unit = {},
    val copy: (String) -> Unit = {},
    val openUrl: (String) -> Unit = {},
    val startTailscale: () -> Unit = {},
    val cancelTailscale: () -> Unit = {},
    val logoutTailscale: () -> Unit = {},
    val usb: (Boolean) -> Unit = {},
    val wifi: (Boolean) -> Unit = {},
    val fixPort: () -> Unit = {},
    val regenerateToken: () -> Unit = {},
    val copyConfig: () -> Unit = {},
    val newCode: () -> Unit = {},
    val removeClient: (String) -> Unit = {},
    val revokeAll: () -> Unit = {},
    val openConversation: ((String) -> Unit)? = null,
    val openDocs: () -> Unit = {},
)

/** 页标题。 */
@Composable
internal fun ConnectPage.title(): String = stringResource(when (this) {
    ConnectPage.Home -> R.string.mcp_title
    ConnectPage.Remote -> R.string.mcp_relay_row
    ConnectPage.Ais -> R.string.connect_ais
    ConnectPage.Conversations -> R.string.mcp_external_title
    ConnectPage.Add -> R.string.connect_add
    ConnectPage.Other -> R.string.connect_other
    ConnectPage.Gateway -> R.string.connect_gateway
    ConnectPage.Cli -> R.string.connect_cli
})

// ---- 主页 ----

@Composable
internal fun ColumnScope.ConnectHome(ui: ConnectAiUi, a: ConnectActions, busy: Boolean = false) {
    Hero(ui, a, busy)
    Spacer(Modifier.height(4.dp))
    GroupCard {
        ListRow(MikaIcons.Person, stringResource(R.string.connect_ais), first = true, onClick = { a.go(ConnectPage.Ais) },
            modifier = Modifier.testTag("connect-ais")) {
            RowValue(if (ui.clients.isEmpty()) stringResource(R.string.connect_ais_none) else stringResource(R.string.connect_ais_count, ui.clients.size))
            RowChevron()
        }
        ListRow(MikaIcons.Plus, stringResource(R.string.connect_add), stringResource(R.string.connect_add_sub),
            onClick = { a.go(ConnectPage.Add) }, modifier = Modifier.testTag("connect-add")) { RowChevron() }
    }
    Spacer(Modifier.height(12.dp))
    GroupCard {
        ListRow(MikaIcons.Link, stringResource(R.string.connect_other), stringResource(R.string.connect_other_sub), first = true,
            onClick = { a.go(ConnectPage.Other) }, modifier = Modifier.testTag("connect-other")) { RowChevron() }
    }
}

@Composable
private fun Hero(ui: ConnectAiUi, a: ConnectActions, busy: Boolean) {
    val h = ui.hero
    val open = if (ui.tailscaleMode) a.startTailscale else ({ a.go(ConnectPage.Gateway) })
    GroupCard(Modifier.testTag("connect-hero")) {
        when (h) {
            is ConnectHero.Ready -> {
                ListRow(MikaIcons.Globe, stringResource(R.string.connect_ready_title),
                    if (h.user != null) stringResource(R.string.ts_ready_sub, h.user) else stringResource(R.string.connect_ready_gateway),
                    first = true, tone = TileTone.Ok,
                    onClick = { a.go(if (ui.tailscaleMode) ConnectPage.Remote else ConnectPage.Gateway) },
                    modifier = Modifier.testTag("connect-remote")) { RowChevron() }
                ValueRow(null, h.address, a.copy, tag = "connect-address")
            }
            is ConnectHero.Login -> {
                ListRow(MikaIcons.Globe, stringResource(R.string.ts_login_title), first = true, tone = TileTone.Warn)
                HeroBody(stringResource(R.string.ts_login_sub)) {
                    MikaButton(stringResource(R.string.ts_login), { a.openUrl(h.url) }, Modifier.fillMaxWidth().testTag("ts-login"))
                    Cancel(busy, a.cancelTailscale)
                }
            }
            is ConnectHero.Funnel -> {
                ListRow(MikaIcons.Globe, stringResource(R.string.ts_funnel_pending), first = true, tone = TileTone.Warn)
                HeroBody(stringResource(R.string.ts_funnel_body, h.user)) {
                    if (h.url.isNotEmpty()) MikaButton(stringResource(R.string.ts_funnel), { a.openUrl(h.url) }, Modifier.fillMaxWidth().testTag("ts-funnel"))
                }
            }
            ConnectHero.Starting -> {
                ListRow(MikaIcons.Globe, stringResource(R.string.ts_starting), first = true)
                HeroBody { Cancel(busy, a.cancelTailscale) }
            }
            ConnectHero.TailscaleFailed -> {
                ListRow(MikaIcons.Globe, stringResource(R.string.ts_failed), stringResource(R.string.connect_down_body), first = true, tone = TileTone.Bad,
                    onClick = { a.go(ConnectPage.Remote) }, modifier = Modifier.testTag("connect-remote")) { RowChevron() }
            }
            is ConnectHero.Gateway -> {
                ListRow(MikaIcons.Globe, stringResource(relayStatus(h.state)), first = true,
                    tone = if (h.state == RelayState.Unauthorized || h.state == RelayState.Incompatible) TileTone.Bad else TileTone.Neutral,
                    onClick = { a.go(ConnectPage.Gateway) }, modifier = Modifier.testTag("connect-remote")) { RowChevron() }
            }
            is ConnectHero.LocalFailed -> {
                ListRow(MikaIcons.Exclaim, stringResource(R.string.mcp_failed, h.message), first = true, tone = TileTone.Bad) {
                    Pill(stringResource(R.string.mcp_change_port), a.fixPort, "connect-fix-port")
                }
            }
            is ConnectHero.Local -> {
                ListRow(MikaIcons.Usb, stringResource(if (h.address == null) R.string.mcp_starting else R.string.connect_local_title),
                    stringResource(R.string.connect_local_sub), first = true)
                if (h.address != null) ValueRow(null, h.address, a.copy, tag = "connect-address")
                ListRow(null, stringResource(R.string.connect_open_remote), stringResource(R.string.connect_open_remote_sub),
                    onClick = if (busy) null else open, modifier = Modifier.testTag("connect-open-remote")) { RowChevron() }
            }
            ConnectHero.Off -> {
                ListRow(MikaIcons.Globe, stringResource(R.string.connect_intro_title), first = true)
                HeroBody(stringResource(if (ui.tailscaleMode) R.string.connect_intro_body else R.string.connect_intro_body_gateway)) {
                    if (ui.tailscaleMode) MikaButton(stringResource(R.string.ts_login_title), a.startTailscale,
                        Modifier.fillMaxWidth().testTag("ts-start"), enabled = !busy)
                    else MikaButton(stringResource(R.string.connect_setup_remote), { a.go(ConnectPage.Gateway) },
                        Modifier.fillMaxWidth().testTag("connect-setup-gateway"))
                }
            }
        }
    }
}

private fun relayStatus(state: RelayState): Int = when (state) {
    RelayState.Online -> R.string.relay_online
    RelayState.Unauthorized -> R.string.relay_unauthorized
    RelayState.Incompatible -> R.string.relay_incompatible
    RelayState.Offline -> R.string.relay_offline
    else -> R.string.relay_connecting
}

@Composable
private fun HeroBody(text: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (text != null) Text(text, style = MikaType.Body, color = MikaTheme.colors.ink2)
        content()
    }
}

@Composable
private fun Cancel(busy: Boolean, onCancel: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        MikaButton(stringResource(R.string.ts_cancel), onCancel, kind = ButtonKind.Text, size = ButtonSize.Small, enabled = !busy,
            modifier = Modifier.testTag("ts-cancel"))
    }
}

/** 行右边的灰胶囊:点了做一件事(复制、换一个、去打开)。整个「连接 AI」只用这一种按钮样子。 */
@Composable
private fun Pill(text: String, onClick: () -> Unit, tag: String? = null, enabled: Boolean = true) {
    MikaButton(text, onClick, kind = ButtonKind.Tonal, size = ButtonSize.Small, enabled = enabled,
        modifier = if (tag != null) Modifier.testTag(tag) else Modifier)
}

/** 会断开连接的动作:红字。 */
@Composable
private fun Danger(text: String, onClick: () -> Unit, tag: String? = null) {
    Text(text, (if (tag != null) Modifier.testTag(tag) else Modifier).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)
        .padding(horizontal = 6.dp, vertical = 6.dp), style = MikaType.Body, color = MikaTheme.colors.bad)
}

/** 一行:可选的标题,下面一个等宽的值(地址、令牌),右边「复制」。 */
@Composable
private fun ValueRow(title: String?, value: String, copy: (String) -> Unit, shown: String = value, tag: String? = null,
                     copyTag: String? = tag?.let { "$it-action" }, enabled: Boolean = true, more: @Composable () -> Unit = {}) {
    val c = MikaTheme.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            if (title != null) Text(title, style = MikaType.Body, color = c.ink)
            Text(shown, if (tag != null) Modifier.testTag(tag) else Modifier, style = MikaType.Hint, color = c.ink2,
                fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(stringResource(R.string.mcp_copy), { copy(value) }, copyTag, enabled)
            more()
        }
    }
}

/** 编号的一步:左边圆圈里的数,做什么,下面是要用的值,右边一个胶囊。不是第一步时上面一条从文字处开始的细线。 */
@Composable
private fun StepRow(n: String?, title: String, first: Boolean = false, value: (@Composable () -> Unit)? = null, action: @Composable () -> Unit) {
    val c = MikaTheme.colors
    Column {
        if (!first) Box(Modifier.fillMaxWidth().padding(start = 48.dp).height(0.5.dp).background(c.hair))
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(20.dp).then(if (n != null) Modifier.border(1.dp, c.ink3.copy(alpha = 0.5f), CircleShape) else Modifier),
                contentAlignment = Alignment.Center) {
                if (n != null) Text(n, style = MikaType.Hint.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = c.ink2)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp, end = 12.dp)) {
                Text(title, style = MikaType.Body, color = c.ink)
                value?.invoke()
            }
            action()
        }
    }
}

@Composable
private fun Mono(text: String, tag: String? = null) {
    Text(text, if (tag != null) Modifier.testTag(tag) else Modifier, style = MikaType.Hint, color = MikaTheme.colors.ink2,
        fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

private fun masked(token: String) = token.take(6) + "…" + token.takeLast(4)

// ---- 远程连接(Tailscale) ----

@Composable
internal fun ColumnScope.ConnectRemote(ui: ConnectAiUi, a: ConnectActions, busy: Boolean = false) {
    var confirm by remember { mutableStateOf(false) }
    val ts = ui.tailscale
    GroupCard {
        when (ts) {
            is TailscaleNode.State.Ready -> {
                ListRow(MikaIcons.Globe, stringResource(R.string.ts_ready_title), stringResource(R.string.ts_ready_sub, ts.user), first = true, tone = TileTone.Ok)
                ValueRow(stringResource(R.string.connect_mcp_address), "${ts.url}/mcp", a.copy, tag = "ts-address")
            }
            is TailscaleNode.State.Failed -> ListRow(MikaIcons.Globe, stringResource(R.string.ts_failed), first = true, tone = TileTone.Bad)
            is TailscaleNode.State.Funnel -> ListRow(MikaIcons.Globe, stringResource(R.string.ts_wait_funnel, ts.user), first = true, tone = TileTone.Warn)
            else -> ListRow(MikaIcons.Globe, stringResource(R.string.ts_starting), first = true)
        }
    }
    if (ui.tailscaleOn) {
        Spacer(Modifier.height(12.dp))
        GroupCard {
            ListRow(null, stringResource(R.string.ts_logout), first = true, titleColor = MikaTheme.colors.bad,
                onClick = if (busy) null else ({ confirm = true }), modifier = Modifier.testTag("ts-logout"))
        }
        FooterNote(stringResource(R.string.ts_logout_sub))
    }
    if (confirm) MikaDialog(onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.ts_logout)) }, text = { Text(stringResource(R.string.ts_logout_body)) },
        confirmButton = { TextButton({ confirm = false; a.logoutTailscale() }) { Text(stringResource(R.string.ts_logout)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } })
}

// ---- 已接入的 AI ----

@Composable
internal fun ColumnScope.ConnectAis(ui: ConnectAiUi, a: ConnectActions, now: Long = System.currentTimeMillis()) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    GroupLabel(stringResource(R.string.connect_ais_authorized))
    GroupCard(Modifier.testTag("connect-clients")) {
        if (ui.clients.isEmpty()) ListRow(null, stringResource(R.string.connect_ais_empty), first = true)
        ui.clients.forEachIndexed { i, c ->
            val approved = DateUtils.formatDateTime(context, c.approvedAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
            val parts = listOfNotNull(c.host.takeIf { it.isNotEmpty() }, stringResource(R.string.relay_web_approved, approved),
                c.lastUsedAt?.let { stringResource(R.string.relay_web_used, DateUtils.getRelativeTimeSpanString(it, now, DateUtils.MINUTE_IN_MILLIS)) })
            ListRow(null, c.name, subtitle = parts.joinToString(" · "), first = i == 0, titleMaxLines = 1) {
                Danger(stringResource(R.string.relay_web_remove), { a.removeClient(c.id) }, "connect-remove-$i")
            }
        }
        if (ui.clients.isNotEmpty()) ListRow(null, stringResource(R.string.relay_web_revoke_all), titleColor = MikaTheme.colors.bad,
            onClick = a.revokeAll, modifier = Modifier.testTag("connect-revoke-all"))
    }
    if (ui.clients.isNotEmpty()) FooterNote(stringResource(R.string.relay_web_remove_note))

    GroupLabel(stringResource(R.string.connect_ais_token_group))
    GroupCard {
        ValueRow(stringResource(R.string.mcp_token), ui.token.orEmpty(), a.copy, shown = ui.token?.let(::masked) ?: "…",
            copyTag = "connect-token-copy", enabled = ui.token != null) {
            Pill(stringResource(R.string.mcp_regenerate), { confirm = true }, "connect-token-new")
        }
    }
    FooterNote(stringResource(R.string.connect_token_foot))

    Spacer(Modifier.height(12.dp))
    GroupCard {
        ListRow(MikaIcons.ListChecks, stringResource(R.string.mcp_external_title), first = true,
            onClick = { a.go(ConnectPage.Conversations) }, modifier = Modifier.testTag("external-conversations-open")) {
            if (ui.conversations > 0) RowValue(stringResource(R.string.mcp_external_count, ui.conversations))
            RowChevron()
        }
    }
    if (confirm) MikaDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.mcp_regenerate_title)) },
        text = { Text(stringResource(R.string.mcp_regenerate_body)) },
        confirmButton = { TextButton({ confirm = false; a.regenerateToken() }) { Text(stringResource(R.string.mcp_regenerate_confirm)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

// ---- 接一个新的 AI ----

/** 各种接法下列的产品名:用户认得的是名字,不是分类。名字是品牌,不翻译(豆包工作有各语言的叫法)。 */
private val URL_PRODUCTS = listOf("claude.ai", "Claude Desktop", "Today")
private val TEXT_PRODUCTS = listOf("Manus", "Claude Code", "Codex")

@Composable
internal fun ColumnScope.ConnectAdd(ui: ConnectAiUi, a: ConnectActions) {
    val sep = stringResource(R.string.connect_list_sep)
    GroupLabel(stringResource(R.string.connect_add_find))
    val mcp = ui.remoteMcp
    Way(URL_PRODUCTS.joinToString(sep), stringResource(R.string.connect_way_url_how), "connect-way-url") {
        if (mcp != null) {
            StepRow("1", stringResource(R.string.connect_step_copy_url), first = true, value = { Mono(mcp, "connect-web-address") }) {
                Pill(stringResource(R.string.mcp_copy), { a.copy(mcp) }, "connect-web-address-action")
            }
            StepRow("2", stringResource(R.string.connect_step_enter_code), value = {
                Text(ui.code.chunked(3).joinToString(" "), Modifier.testTag("relay-web-code"),
                    style = MikaType.Title.copy(fontSize = 20.sp, letterSpacing = 3.sp), color = MikaTheme.colors.ink)
            }) { Pill(stringResource(R.string.relay_web_new_code), a.newCode, "relay-web-code-action") }
        } else NeedRemote(a)
    }
    FooterNote(stringResource(if (mcp != null) R.string.connect_code_once else R.string.connect_url_needs_remote))
    Way(TEXT_PRODUCTS.joinToString(sep), stringResource(R.string.connect_way_text_how), "connect-way-text") {
        StepRow("1", stringResource(R.string.connect_step_send_text), first = true) {
            Pill(stringResource(R.string.mcp_copy), { a.copy(ui.prompt) }, "computer-copy-ai-action")
        }
        val token = ui.token
        if (token != null) StepRow("2", stringResource(R.string.connect_step_give_token), value = { Mono(masked(token)) }) {
            Pill(stringResource(R.string.mcp_copy), { a.copy(token) }, "connect-text-token-action")
        }
    }
    FooterNote(stringResource(if (mcp != null) R.string.connect_text_remote else R.string.connect_text_local))
    Way(listOf("WorkBuddy", stringResource(R.string.connect_doubao)).joinToString(sep), stringResource(R.string.connect_way_config_how), "connect-way-config") {
        val url = ui.configUrl
        val token = ui.token
        if (url != null && token != null) {
            StepRow("1", stringResource(R.string.connect_step_server_url), first = true, value = { Mono(url) }) {
                Pill(stringResource(R.string.mcp_copy), { a.copy(url) }, "connect-server-url-action")
            }
            StepRow("2", stringResource(R.string.connect_step_header_name), value = { Mono(HEADER) }) {
                Pill(stringResource(R.string.mcp_copy), { a.copy(HEADER) }, "connect-header-name-action")
            }
            StepRow("3", stringResource(R.string.connect_step_header_value), value = { Mono("Bearer " + masked(token)) }) {
                Pill(stringResource(R.string.mcp_copy), { a.copy("Bearer $token") }, "connect-header-value-action")
            }
            OrSeparator(stringResource(R.string.connect_or_config))
            ListRow(null, stringResource(R.string.connect_way_config_field), stringResource(R.string.connect_config_has_all), first = true) {
                Pill(stringResource(R.string.mcp_copy), a.copyConfig, "connect-copy-config-action")
            }
        } else NeedRemote(a)
    }
    FooterNote(stringResource(R.string.connect_header_foot))
    FooterNote(stringResource(R.string.connect_add_foot), Modifier.padding(top = 8.dp))
}

/** 别的 AI 填的请求头名:和 MCP 配置里的一样。 */
private const val HEADER = "Authorization"

/** 「或者」:一段空白,一条中间写字的细线,下面是另一种用法,不像下一步。 */
@Composable
private fun OrSeparator(text: String) {
    val c = MikaTheme.colors
    Box(Modifier.fillMaxWidth().height(6.dp).background(c.fill))
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(0.5.dp).background(c.hair))
        Text(text, Modifier.padding(horizontal = 10.dp), style = MikaType.Hint, color = c.ink3)
        Box(Modifier.weight(1f).height(0.5.dp).background(c.hair))
    }
}

@Composable
private fun NeedRemote(a: ConnectActions) {
    StepRow("!", stringResource(R.string.connect_need_remote), first = true) { Pill(stringResource(R.string.connect_go_open), a.home) }
}

/** 一种接法:标题是产品名(找自己的 AI),下面一行灰字说怎么接,再下面一步一行。 */
@Composable
private fun Way(products: String, how: String, tag: String, content: @Composable ColumnScope.() -> Unit) {
    val c = MikaTheme.colors
    GroupCard(Modifier.testTag(tag)) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 15.dp, bottom = 11.dp)) {
            // 名字里的空格换成不断行空格:换行只在名字之间
            Text(products.replace(' ', '\u00A0'), style = MikaType.BodyStrong, color = c.ink)
            Text(how, Modifier.padding(top = 3.dp), style = MikaType.Caption, color = c.ink3)
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.hair))
        content()
    }
}

// ---- 其他连接方式 ----

@Composable
internal fun ColumnScope.ConnectOther(ui: ConnectAiUi, a: ConnectActions) {
    GroupLabel(stringResource(R.string.connect_near_group))
    GroupCard(note = if (ui.wifi) stringResource(R.string.mcp_wifi_foot) else null) {
        ListRow(MikaIcons.Usb, stringResource(R.string.mcp_usb_title), stringResource(R.string.mcp_usb_sub), first = true,
            onClick = { a.usb(!ui.usb) }) { MikaSwitch(ui.usb, a.usb, Modifier.testTag("mcp-usb")) }
        ListRow(MikaIcons.Wifi, stringResource(R.string.mcp_network_title), stringResource(R.string.mcp_wifi_sub),
            onClick = { a.wifi(!ui.wifi) }) { MikaSwitch(ui.wifi, a.wifi, Modifier.testTag("mcp-enabled")) }
        (ui.server as? McpServerState.Failed)?.takeIf { ui.local }?.let { f ->
            ListRow(MikaIcons.Exclaim, stringResource(R.string.mcp_failed, f.message), tone = TileTone.Bad) {
                Pill(stringResource(R.string.mcp_change_port), a.fixPort)
            }
        }
        // 开了 Wi-Fi:本机地址列在开关下面,点一下复制
        if (ui.wifi) {
            if (ui.addresses.isEmpty()) ListRow(MikaIcons.Link, stringResource(R.string.mcp_no_address))
            ui.addresses.forEach { address ->
                ValueRow(stringResource(R.string.connect_local_address), "http://$address:${ui.port}", a.copy, tag = "computer-address")
            }
        }
    }
    GroupLabel(stringResource(R.string.connect_far_group))
    GroupCard {
        ListRow(MikaIcons.Cloud, stringResource(R.string.connect_gateway), stringResource(R.string.connect_gateway_sub), first = true,
            onClick = { a.go(ConnectPage.Gateway) }, modifier = Modifier.testTag("connect-gateway")) {
            if (!ui.tailscaleMode && ui.relayPaired) RowValue(stringResource(R.string.connect_in_use))
            RowChevron()
        }
    }
    Spacer(Modifier.height(12.dp))
    GroupCard {
        ListRow(MikaIcons.Terminal, stringResource(R.string.connect_cli), stringResource(R.string.connect_cli_sub), first = true,
            onClick = { a.go(ConnectPage.Cli) }, modifier = Modifier.testTag("connect-cli")) { RowChevron() }
    }
}

// ---- 命令行和 Skill ----

@Composable
internal fun ColumnScope.ConnectCli(ui: ConnectAiUi, a: ConnectActions) {
    GroupCard {
        ValueRow(stringResource(R.string.mcp_token), ui.token.orEmpty(), a.copy, shown = ui.token?.let(::masked) ?: "…",
            copyTag = "connect-cli-token", enabled = ui.token != null)
        ListRow(null, stringResource(R.string.connect_cli_docs), onClick = a.openDocs,
            modifier = Modifier.testTag("computer-manual")) { RowChevron() }
    }
    FooterNote(stringResource(R.string.connect_cli_body))
}
