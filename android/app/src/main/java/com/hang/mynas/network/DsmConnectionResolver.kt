package com.hang.mynas.network

import com.hang.mynas.core.model.ConnectionRoute
import com.hang.mynas.domain.ApiCapability
import com.hang.mynas.domain.DsmFailure
import com.hang.mynas.domain.DsmErrorKind
import com.hang.mynas.domain.NasProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI

internal data class DiscoveredConnection(
    val profile: NasProfile,
    val capabilities: Map<String, ApiCapability>,
    val route: ConnectionRoute = ConnectionRoute.EXTERNAL_DIRECT,
)

enum class ConnectionStatus {
    PREPARING,
    CONNECTING_DIRECT,
    LOOKING_UP_QUICK_CONNECT,
    TRYING_LOCAL,
    TRYING_EXTERNAL,
    ESTABLISHING_RELAY,
    RESTORING_SESSION,
    AUTHENTICATING,
}

/**
 * 登录前只使用不含凭据的能力发现探测连接候选。
 * 找到可信连接后，调用方才可以提交账号、密码和验证码。
 */
internal class DsmConnectionResolver(
    private val api: DsmApiClient,
    private val quickConnect: DsmQuickConnectResolver = api.quickConnectResolver(),
    private val localProbeTimeoutMs: Long = DEFAULT_LOCAL_PROBE_TIMEOUT_MS,
    private val externalProbeTimeoutMs: Long = DEFAULT_EXTERNAL_PROBE_TIMEOUT_MS,
) {
    suspend fun discover(
        profile: NasProfile,
        skipLocal: Boolean = false,
        onStatus: (ConnectionStatus) -> Unit = {},
    ): DiscoveredConnection {
        val parsed = NasAddressParser.parse(profile.address, profile.port)
        if (parsed.kind == NasAddressKind.DIRECT) {
            onStatus(ConnectionStatus.CONNECTING_DIRECT)
            val directRoute = if (isLocalHost(parsed.host)) ConnectionRoute.LOCAL_DIRECT else ConnectionRoute.EXTERNAL_DIRECT
            return discoverDirect(profile, parsed, directRoute)
        }

        onStatus(ConnectionStatus.LOOKING_UP_QUICK_CONNECT)
        val endpoints = try {
            quickConnect.resolve(parsed.host)
        } catch (error: DsmFailure) {
            if (error.kind == DsmErrorKind.QUICK_CONNECT_DIRECT_UNAVAILABLE) {
                emptyList()
            } else {
                throw error
            }
        }

        val localEndpoints = if (skipLocal) emptyList() else endpoints.filter { it.kind == QuickConnectEndpointKind.LOCAL }
        val externalEndpoints = endpoints.filter { it.kind != QuickConnectEndpointKind.LOCAL }
        var lastDirectFailure: DsmFailure? = null

        // 阶段 1：并发快探全部局域网候选地址（默认上限 2.5 秒），跨网段 Wi-Fi 时迅速跳过而不卡死数十秒。
        if (localEndpoints.isNotEmpty()) {
            onStatus(ConnectionStatus.TRYING_LOCAL)
            when (val localResult = probeGroupConcurrently(profile, localEndpoints, localProbeTimeoutMs)) {
                is GroupProbeResult.Success -> return localResult.connection
                is GroupProbeResult.Fatal -> throw localResult.failure
                is GroupProbeResult.Exhausted -> lastDirectFailure = localResult.lastFailure ?: lastDirectFailure
            }
        }

        // 阶段 2：并发探测公网直连候选地址（默认上限 5 秒），不可达时迅速回退至中转。
        if (externalEndpoints.isNotEmpty()) {
            onStatus(ConnectionStatus.TRYING_EXTERNAL)
            when (val externalResult = probeGroupConcurrently(profile, externalEndpoints, externalProbeTimeoutMs)) {
                is GroupProbeResult.Success -> return externalResult.connection
                is GroupProbeResult.Fatal -> throw externalResult.failure
                is GroupProbeResult.Exhausted -> lastDirectFailure = externalResult.lastFailure ?: lastDirectFailure
            }
        }

        onStatus(ConnectionStatus.ESTABLISHING_RELAY)
        return try {
            val relay = quickConnect.requestRelay(parsed.host)
            val connectionProfile = profile.copy(
                address = "https://${relay.host}",
                port = relay.port,
            )
            DiscoveredConnection(connectionProfile, api.discover(connectionProfile), route = ConnectionRoute.QUICK_CONNECT_RELAY)
        } catch (error: CancellationException) {
            throw error
        } catch (error: DsmFailure) {
            throw if (error.kind == DsmErrorKind.QUICK_CONNECT_RELAY_UNAVAILABLE) {
                lastDirectFailure ?: error
            } else {
                error
            }
        }
    }

    private sealed interface DirectOutcome {
        data class Success(val capabilities: Map<String, ApiCapability>) : DirectOutcome
        data class Failed(val failure: DsmFailure) : DirectOutcome
    }

    /**
     * 直连地址逐一探测候选。局域网里常见「填了 https 但端口其实是 HTTP」「端口是公网映射端口，
     * 内网 DSM 实际在 5001/5000」等情况，因此按用户原意优先，再自动换协议与 DSM 默认端口。
     * 自签证书不会中断探测：先记为候选错误，只有全部候选都失败时才把指纹交给用户核对。
     */
    private suspend fun discoverDirect(
        profile: NasProfile,
        parsed: ParsedNasAddress,
        route: ConnectionRoute,
    ): DiscoveredConnection {
        var certificateFailure: DsmFailure? = null
        var lastFailure: DsmFailure? = null
        for (candidate in directCandidates(profile, parsed)) {
            val outcome = withTimeoutOrNull(DIRECT_CANDIDATE_TIMEOUT_MS) {
                try {
                    val capabilities = api.discover(candidate)
                    if (capabilities.isEmpty()) {
                        DirectOutcome.Failed(
                            DsmFailure(
                                null,
                                "The NAS returned an unrecognized response",
                                "Make sure the address points to DSM and try again.",
                                kind = DsmErrorKind.INVALID_RESPONSE,
                            )
                        )
                    } else {
                        DirectOutcome.Success(capabilities)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: DsmFailure) {
                    DirectOutcome.Failed(error)
                }
            }
            val failure = when (outcome) {
                is DirectOutcome.Success -> return DiscoveredConnection(candidate, outcome.capabilities, route)
                is DirectOutcome.Failed -> outcome.failure
                null -> DsmFailure(
                    null,
                    "Could not connect to the NAS",
                    "Check the network connection and NAS address.",
                    kind = DsmErrorKind.CONNECTION_FAILED,
                )
            }
            if (failure.certificateReview != null) {
                if (certificateFailure == null) certificateFailure = failure
            } else if (failure.kind == DsmErrorKind.LOCAL_NETWORK_PERMISSION_REQUIRED ||
                failure.kind == DsmErrorKind.INSECURE_ADDRESS
            ) {
                throw failure
            }
            lastFailure = failure
        }
        throw certificateFailure ?: lastFailure ?: DsmFailure(
            null,
            "Could not connect to the NAS",
            "Check the network connection and NAS address.",
            kind = DsmErrorKind.CONNECTION_FAILED,
        )
    }

    /**
     * 仅并发快探 QuickConnect 返回的局域网候选地址（用于切回同局域网 Wi-Fi 时无感升级为局域网直连）。
     * 不可达或发生非致命异常时返回 null，不影响当前已有远程连接。
     */
    suspend fun probeLocalOnly(profile: NasProfile): DiscoveredConnection? {
        val parsed = NasAddressParser.parse(profile.address, profile.port)
        if (parsed.kind != NasAddressKind.QUICK_CONNECT) return null
        val endpoints = runCatching { quickConnect.resolve(parsed.host) }.getOrNull().orEmpty()
        val localEndpoints = endpoints.filter { it.kind == QuickConnectEndpointKind.LOCAL }
        if (localEndpoints.isEmpty()) return null
        return when (val result = probeGroupConcurrently(profile, localEndpoints, localProbeTimeoutMs)) {
            is GroupProbeResult.Success -> result.connection
            else -> null
        }
    }

    private sealed interface ProbeOutcome {
        data class Connected(val connection: DiscoveredConnection) : ProbeOutcome
        data class Failed(val failure: DsmFailure) : ProbeOutcome
    }

    private sealed interface GroupProbeResult {
        data class Success(val connection: DiscoveredConnection) : GroupProbeResult
        data class Fatal(val failure: DsmFailure) : GroupProbeResult
        data class Exhausted(val lastFailure: DsmFailure?) : GroupProbeResult
    }

    private suspend fun probeGroupConcurrently(
        profile: NasProfile,
        endpoints: List<QuickConnectEndpoint>,
        timeoutMs: Long,
    ): GroupProbeResult {
        if (endpoints.isEmpty()) return GroupProbeResult.Exhausted(null)
        return coroutineScope {
            val results = Channel<ProbeOutcome>(endpoints.size)
            endpoints.forEach { endpoint ->
                launch {
                    val connectionProfile = profile.copy(
                        address = "https://${endpoint.host}",
                        port = profile.port ?: endpoint.port,
                    )
                    val route = if (endpoint.kind == QuickConnectEndpointKind.LOCAL) {
                        ConnectionRoute.QUICK_CONNECT_LAN
                    } else {
                        ConnectionRoute.QUICK_CONNECT_WAN
                    }
                    try {
                        val caps = api.discover(connectionProfile)
                        results.trySend(ProbeOutcome.Connected(DiscoveredConnection(connectionProfile, caps, route = route)))
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: DsmFailure) {
                        results.trySend(ProbeOutcome.Failed(error))
                    }
                }
            }

            var lastFailure: DsmFailure? = null
            var fatalFailure: DsmFailure? = null
            var winner: DiscoveredConnection? = null

            withTimeoutOrNull(timeoutMs) {
                repeat(endpoints.size) {
                    when (val outcome = results.receive()) {
                        is ProbeOutcome.Connected -> {
                            winner = outcome.connection
                            return@withTimeoutOrNull
                        }
                        is ProbeOutcome.Failed -> {
                            if (outcome.failure.stopsConnectionFallback()) {
                                fatalFailure = outcome.failure
                                return@withTimeoutOrNull
                            }
                            lastFailure = outcome.failure
                        }
                    }
                }
            }

            // 只要拿到首个可用连接、遇到必须阻断的证书/本地网络异常或超过时限，立即取消剩余悬挂探测。
            coroutineContext.cancelChildren()
            results.close()

            when {
                winner != null -> GroupProbeResult.Success(winner!!)
                fatalFailure != null -> GroupProbeResult.Fatal(fatalFailure!!)
                else -> GroupProbeResult.Exhausted(lastFailure)
            }
        }
    }

    private fun isLocalHost(host: String): Boolean {
        val clean = host.trim().lowercase()
        return clean.endsWith(".local") ||
            clean.startsWith("192.168.") ||
            clean.startsWith("10.") ||
            clean.startsWith("127.") ||
            Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\.").containsMatchIn(clean)
    }

    private companion object {
        const val DEFAULT_LOCAL_PROBE_TIMEOUT_MS = 2_500L
        const val DEFAULT_EXTERNAL_PROBE_TIMEOUT_MS = 5_000L
        const val DIRECT_CANDIDATE_TIMEOUT_MS = 8_000L
    }
}

/**
 * 局域网直连候选清单：第一项始终是用户填写的地址与端口，之后依次尝试同端口的另一协议、
 * DSM 默认 HTTPS/HTTP 端口。公网域名只保留用户填写的协议与端口，不做协议降级。
 */
internal fun directCandidates(profile: NasProfile, parsed: ParsedNasAddress): List<NasProfile> {
    val isLocal = isLocalNetworkHost(parsed.host)
    val schemes = if (isLocal) {
        listOf(parsed.scheme, if (parsed.scheme == "https") "http" else "https")
    } else {
        listOf(parsed.scheme)
    }
    val ports = buildList {
        add(parsed.port)
        if (isLocal) {
            if (parsed.scheme == "http") {
                add(DEFAULT_DSM_HTTP_PORT)
                add(DEFAULT_DSM_HTTPS_PORT)
            } else {
                add(DEFAULT_DSM_HTTPS_PORT)
                add(DEFAULT_DSM_HTTP_PORT)
                add(DEFAULT_HTTPS_PORT)
            }
        }
    }.distinct()
    val path = runCatching {
        val raw = profile.address.trim()
        URI(if ("://" in raw) raw else "https://$raw").path.orEmpty().trimEnd('/')
    }.getOrNull().orEmpty().takeIf { it.isNotBlank() && it != "/" }.orEmpty()
    return buildList {
        ports.forEach { port ->
            schemes.forEach { scheme ->
                add(profile.copy(address = "$scheme://${parsed.host}$path", port = port))
            }
        }
    }
}

private const val DEFAULT_DSM_HTTPS_PORT = 5_001
private const val DEFAULT_DSM_HTTP_PORT = 5_000
private const val DEFAULT_HTTPS_PORT = 443
