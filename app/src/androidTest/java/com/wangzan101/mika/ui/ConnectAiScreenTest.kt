package com.wangzan101.mika.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.mika.ChineseUi
import com.wangzan101.mika.core.remote.OAuthClientInfo
import com.wangzan101.mika.core.remote.RelayState
import com.wangzan101.mika.core.remote.TailscaleNode
import com.wangzan101.mika.mcp.McpServerState
import com.wangzan101.mika.mcp.ui.ConnectActions
import com.wangzan101.mika.mcp.ui.ConnectAiPage
import com.wangzan101.mika.mcp.ui.ConnectAiUi
import com.wangzan101.mika.mcp.ui.ConnectPage
import com.wangzan101.mika.ui.theme.MikaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 「连接 AI」各页:一层一页,主页只有状态卡和三行;按钮只回调,不碰真的连法。 */
@RunWith(AndroidJUnit4::class)
class ConnectAiScreenTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()
    @get:Rule val compose = createComposeRule()

    private val off = ConnectAiUi(McpServerState.Off, usb = false, wifi = false, port = 8765, prompt = "PROMPT")
    private val ready = off.copy(tailscaleOn = true, tailscale = TailscaleNode.State.Ready("https://m.ts.net", "me@github"),
        publicBase = "https://m.ts.net", token = "example-ui-test-value", code = "482913",
        clients = listOf(OAuthClientInfo("c1", "Claude", "claude.ai", 1_700_000_000_000, null),
            OAuthClientInfo("c2", "Today", "api.today.ai", 1_700_000_000_000, null)), conversations = 8)
    private val ui = mutableStateOf(off)
    private val page = mutableStateOf(ConnectPage.Home)
    private val went = mutableListOf<ConnectPage>()
    private val copied = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private val usb = mutableListOf<Boolean>()
    private val wifi = mutableListOf<Boolean>()
    private val removed = mutableListOf<String>()
    private var started = 0
    private var home = 0
    private var fixPort = 0
    private var regenerated = 0
    private var config = 0
    private var newCode = 0
    private var revoked = 0
    private var docs = 0
    private var loggedOut = 0

    private fun show(initial: ConnectAiUi, at: ConnectPage = ConnectPage.Home) {
        ui.value = initial; page.value = at
        val actions = ConnectActions(go = { went += it }, home = { home++ }, copy = { copied += it }, openUrl = { opened += it },
            startTailscale = { started++ }, logoutTailscale = { loggedOut++ }, usb = { usb += it }, wifi = { wifi += it },
            fixPort = { fixPort++ }, regenerateToken = { regenerated++ }, copyConfig = { config++ }, newCode = { newCode++ },
            removeClient = { removed += it }, revokeAll = { revoked++ }, openDocs = { docs++ })
        compose.setContent { MikaTheme { ConnectAiPage(page.value, ui.value, actions, onBack = {}) } }
    }

    private fun tag(t: String) = compose.onNodeWithTag(t).performScrollTo()

    @Test fun firstVisitHasOnlySignInAndThreeRows() {
        show(off)
        compose.onNodeWithText("连接 AI").assertIsDisplayed()
        compose.onNodeWithText("让别的 AI 用 Mika").assertIsDisplayed()
        tag("ts-start").performClick()
        assertEquals(1, started)
        // 别的路、令牌、开关都不在主页
        compose.onNodeWithTag("mcp-usb").assertDoesNotExist()
        compose.onNodeWithText("访问令牌").assertDoesNotExist()
        tag("connect-ais").performClick(); tag("connect-add").performClick(); tag("connect-other").performClick()
        assertEquals(listOf(ConnectPage.Ais, ConnectPage.Add, ConnectPage.Other), went)
        compose.onNodeWithText("没有").assertIsDisplayed()
    }

    @Test fun readyShowsTheAddressAndOpensTheRemotePage() {
        show(ready)
        compose.onNodeWithText("已就绪 · 在哪都能连").assertIsDisplayed()
        compose.onNodeWithText("经 Tailscale · me@github").assertIsDisplayed()
        compose.onNodeWithText("2 个").assertIsDisplayed()
        tag("connect-address-action").performClick()
        assertEquals(listOf("https://m.ts.net/mcp"), copied)
        tag("connect-remote").performClick()
        assertEquals(listOf(ConnectPage.Remote), went)
    }

    @Test fun signInStepsOpenTheirPagesInTheBrowser() {
        show(off.copy(tailscaleOn = true, tailscale = TailscaleNode.State.Starting))
        compose.onNodeWithText("正在连接 Tailscale…").assertIsDisplayed()
        compose.runOnIdle { ui.value = ui.value.copy(tailscale = TailscaleNode.State.Login("https://login.tailscale.com/a/x")) }
        tag("ts-login").performClick()
        compose.runOnIdle { ui.value = ui.value.copy(tailscale = TailscaleNode.State.Funnel("https://login.tailscale.com/f/x", "me@github")) }
        compose.onNodeWithText("已登录 me@github", substring = true).assertIsDisplayed()
        tag("ts-funnel").performClick()
        assertEquals(listOf("https://login.tailscale.com/a/x", "https://login.tailscale.com/f/x"), opened)
        compose.runOnIdle { ui.value = ui.value.copy(tailscale = TailscaleNode.State.Failed("x")) }
        compose.onNodeWithText("连接出错，正在重试").assertIsDisplayed()
    }

    @Test fun onlyNearbyShowsTheLocalAddressAndLeadsBackToRemote() {
        show(off.copy(usb = true, server = McpServerState.Listening(8765)))
        compose.onNodeWithText("只在身边能连").assertIsDisplayed()
        compose.onNodeWithText("http://127.0.0.1:8765/mcp").assertIsDisplayed()
        tag("connect-open-remote").performClick()
        assertEquals(1, started)
        compose.runOnIdle { ui.value = ui.value.copy(server = McpServerState.Failed("port busy")) }
        compose.onNodeWithText("port busy", substring = true).assertIsDisplayed()
        compose.onNodeWithText("换个端口").performClick()
        assertEquals(1, fixPort)
    }

    @Test fun gatewayModeLeadsToTheGatewayPage() {
        show(off.copy(tailscaleMode = false))
        tag("connect-setup-gateway").performClick()
        compose.runOnIdle { ui.value = ui.value.copy(relayPaired = true, relayEnabled = true, relayState = RelayState.Unauthorized) }
        compose.onNodeWithText("配对已失效或被撤销，请重新配对网关").assertIsDisplayed()
        compose.runOnIdle { ui.value = ui.value.copy(relayState = RelayState.Online, publicBase = "https://relay.example") }
        compose.onNodeWithText("经自建网关").assertIsDisplayed()
        tag("connect-remote").performClick()
        assertEquals(listOf(ConnectPage.Gateway, ConnectPage.Gateway), went)
    }

    @Test fun addShowsAllThreeWaysOnOnePage() {
        show(ready, ConnectPage.Add)
        compose.onNodeWithText("在它的「添加连接器」里填网址").assertIsDisplayed()
        tag("connect-way-text"); tag("connect-way-config")
        compose.onNodeWithText("Manus", substring = true).assertIsDisplayed()
        compose.onNodeWithText("豆包工作", substring = true).assertIsDisplayed()
        tag("connect-web-address-action").performClick()
        compose.onNodeWithText("482 913").assertIsDisplayed()
        tag("relay-web-code-action").performClick()
        tag("computer-copy-ai-action").performClick()
        tag("connect-text-token-action").performClick()
        tag("connect-server-url-action").performClick()
        tag("connect-header-name-action").performClick()
        tag("connect-header-value-action").performClick()
        tag("connect-copy-config-action").performClick()
        assertEquals(listOf("https://m.ts.net/mcp", "PROMPT", "example-ui-test-value", "https://m.ts.net/mcp", "Authorization",
            "Bearer example-ui-test-value"), copied)
        assertEquals(1, newCode); assertEquals(1, config)
        // 远程没开:网址和配置两块只让人先去打开远程
        compose.runOnIdle { ui.value = off.copy(token = "t") }
        compose.onAllNodesWithTag("connect-web-address").assertCountEquals(0)
        compose.onAllNodes(hasText("去打开") and hasClickAction()).assertCountEquals(2)
        compose.onAllNodes(hasText("去打开") and hasClickAction()).onLast().performScrollTo().performClick()
        assertEquals(1, home)
    }

    @Test fun connectedAisListsAuthorizedOnesAndTheToken() {
        show(ready, ConnectPage.Ais)
        compose.onNodeWithText("Claude").assertIsDisplayed()
        compose.onAllNodes(hasText("移除") and hasClickAction())[1].performClick()
        assertEquals(listOf("c2"), removed)
        compose.onNodeWithText("全部撤销").performScrollTo().performClick()
        assertEquals(1, revoked)
        tag("connect-token-copy").performClick()
        assertEquals(listOf("example-ui-test-value"), copied)
        tag("connect-token-new").performClick()
        compose.onAllNodes(hasText("换") and hasClickAction()).onLast().performClick()
        assertEquals(1, regenerated)
        compose.onNodeWithText("8 段").performScrollTo().assertIsDisplayed()
        tag("external-conversations-open").performClick()
        assertEquals(listOf(ConnectPage.Conversations), went)
    }

    @Test fun otherWaysHoldTheSwitchesGatewayAndCommandLine() {
        show(off.copy(wifi = true, server = McpServerState.Listening(8765), addresses = listOf("192.168.1.23")), ConnectPage.Other)
        tag("mcp-usb").performClick(); tag("mcp-enabled").performClick()
        assertEquals(listOf(true), usb); assertEquals(listOf(false), wifi)
        compose.onNodeWithText("http://192.168.1.23:8765").performScrollTo().assertIsDisplayed()
        tag("computer-address-action").performClick()
        assertEquals(listOf("http://192.168.1.23:8765"), copied)
        tag("connect-gateway").performClick(); tag("connect-cli").performClick()
        assertEquals(listOf(ConnectPage.Gateway, ConnectPage.Cli), went)
    }

    @Test fun commandLinePageGivesTheTokenAndDocs() {
        show(ready, ConnectPage.Cli)
        tag("connect-cli-token").performClick()
        tag("computer-manual").performClick()
        assertEquals(listOf("example-ui-test-value"), copied)
        assertEquals(1, docs)
    }

    @Test fun remotePageCopiesTheAddressAndSignsOutAfterConfirming() {
        show(ready, ConnectPage.Remote)
        compose.onNodeWithText("https://m.ts.net/mcp").assertIsDisplayed()
        tag("ts-address-action").performClick()
        tag("ts-logout").performClick()
        compose.onAllNodes(hasText("退出 Tailscale") and hasClickAction()).onLast().performClick()
        assertEquals(1, loggedOut)
        assertTrue(copied == listOf("https://m.ts.net/mcp"))
    }
}
