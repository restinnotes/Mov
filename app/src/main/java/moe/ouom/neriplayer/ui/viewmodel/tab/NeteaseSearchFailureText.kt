package moe.ouom.neriplayer.ui.viewmodel.tab

import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.netease.NeteaseApiException
import moe.ouom.neriplayer.core.api.netease.NeteaseRiskControlException
import moe.ouom.neriplayer.core.api.netease.NeteaseThrottledException

/** 网易云搜索失败原因：风控、限流和服务端业务码给出明确提示 */
internal fun neteaseSearchFailureReason(
    error: Exception,
    getString: (Int, Array<out Any>) -> String
): String = when (error) {
    is NeteaseRiskControlException -> getString(R.string.error_netease_risk_control, arrayOf(error.code))
    is NeteaseThrottledException -> getString(R.string.error_netease_throttled, arrayOf(error.code))
    is NeteaseApiException -> getString(R.string.error_netease_api_code, arrayOf(error.code))
    else -> error.message ?: getString(R.string.github_sync_failed_message, emptyArray())
}
