package moe.ouom.neriplayer.ui.viewmodel.tab

import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.netease.NeteaseApiException
import moe.ouom.neriplayer.core.api.netease.NeteaseRiskControlException
import moe.ouom.neriplayer.core.api.netease.NeteaseThrottledException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.json.JSONException

/** 网易云搜索失败原因：风控、限流和服务端业务码给出明确提示 */
internal fun neteaseSearchFailureReason(
    error: Exception,
    getString: (Int, Array<out Any>) -> String
): String = when (error) {
    is NeteaseRiskControlException -> getString(R.string.error_netease_risk_control, arrayOf(error.code))
    is NeteaseThrottledException -> getString(R.string.error_netease_throttled, arrayOf(error.code))
    is NeteaseApiException -> when (error.code) {
        301, 50000005 -> getString(R.string.netease_login_required_search, emptyArray())
        429 -> getString(R.string.error_netease_throttled, arrayOf(error.code))
        else -> getString(R.string.error_netease_api_code, arrayOf(error.code))
    }
    is NeteaseUnexpectedSearchResponse, is JSONException ->
        getString(R.string.error_netease_response_format, emptyArray())
    is UnknownHostException, is SocketTimeoutException ->
        getString(R.string.error_netease_connection, emptyArray())
    else -> getString(R.string.error_netease_request_failed, emptyArray())
}
