package com.wangzan101.mika.core.net

import java.net.InetAddress
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockWebServer

// MockWebServer.url() 会对监听地址做反向解析，得到的机器名不一定被识别为本地地址。
internal const val MOCK_LOOPBACK = "127.0.0.1"

internal fun MockWebServer.startOnLoopback() = start(InetAddress.getByName(MOCK_LOOPBACK), 0)

internal fun MockWebServer.loopbackUrl(path: String): HttpUrl =
    checkNotNull("http://$MOCK_LOOPBACK:$port/".toHttpUrl().resolve(path))
