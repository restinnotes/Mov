package moe.ouom.neriplayer.core.api.netease

import java.security.SecureRandom
import java.util.Locale

enum class NeteaseRealIpMode {
    DISABLED,
    AUTO_CN,
    CUSTOM;

    fun storageName(): String = name

    companion object {
        fun fromStorage(raw: String?): NeteaseRealIpMode {
            val normalized = raw?.trim()?.uppercase(Locale.ROOT)
            return entries.firstOrNull { it.name == normalized } ?: AUTO_CN
        }
    }
}

data class NeteaseRealIpConfig(
    val mode: NeteaseRealIpMode = NeteaseRealIpMode.AUTO_CN,
    val customIp: String = ""
)

/**
 * 为网易云 API 请求提供可选的 X-Real-IP / X-Forwarded-For 头。
 * AUTO_CN 模式从国内三大运营商家宽/城域网常见公开网段（避开常见云厂商段）生成会话内稳定 IP，
 * 在出现风控或限流码时可调用 [rotateSessionIp] 切换下一段。
 */
internal class NeteaseRealIpResolver(
    private val random: SecureRandom = SecureRandom()
) {
    @Volatile
    private var config = NeteaseRealIpConfig()

    @Volatile
    private var sessionAutoIp: String = generateMainlandResidentialIp()

    fun updateConfig(mode: NeteaseRealIpMode, customIp: String = "") {
        val sanitizedCustom = customIp.trim()
        config = NeteaseRealIpConfig(mode = mode, customIp = sanitizedCustom)
    }

    fun currentConfig(): NeteaseRealIpConfig = config

    fun resolveHeaderIpOrNull(): String? {
        val current = config
        return when (current.mode) {
            NeteaseRealIpMode.DISABLED -> null
            NeteaseRealIpMode.AUTO_CN -> sessionAutoIp
            NeteaseRealIpMode.CUSTOM -> current.customIp.takeIf(::isValidIpLiteral)
        }
    }

    fun rotateSessionIp(): String? {
        sessionAutoIp = generateMainlandResidentialIp()
        return resolveHeaderIpOrNull()
    }

    internal fun generateMainlandResidentialIp(): String {
        val prefix = CN_ISP_RESIDENTIAL_PREFIXES[random.nextInt(CN_ISP_RESIDENTIAL_PREFIXES.size)]
        val octet3 = random.nextInt(254) + 1
        val octet4 = random.nextInt(254) + 1
        return "${prefix.first}.${prefix.second}.$octet3.$octet4"
    }

    companion object {
        // 国内三大运营商公开城域/宽带常见前缀（避开常见公有云机房段）
        private val CN_ISP_RESIDENTIAL_PREFIXES = listOf(
            58 to 240,  // China Unicom Jiangsu
            59 to 36,   // China Telecom Guangdong
            61 to 140,  // China Telecom Guangdong
            111 to 192, // China Unicom Beijing
            112 to 64,  // China Mobile Shanghai
            113 to 87,  // China Telecom Shenzhen
            114 to 80,  // China Telecom Shanghai
            116 to 224, // China Telecom Shanghai
            117 to 136, // China Mobile
            119 to 122, // China Telecom Guangdong
            120 to 229, // China Mobile Guangdong
            123 to 112, // China Unicom Beijing
            171 to 212, // China Telecom Sichuan
            183 to 128, // China Telecom Zhejiang
            218 to 104, // China Unicom
            221 to 224, // China Unicom Jiangsu
            222 to 64   // China Telecom Shanghai
        )

        fun isValidIpLiteral(candidate: String): Boolean {
            val trimmed = candidate.trim()
            if (trimmed.isBlank()) return false
            val ipv4Parts = trimmed.split('.')
            if (ipv4Parts.size == 4) {
                return ipv4Parts.all { part ->
                    part.isNotEmpty() &&
                        part.length <= 3 &&
                        part.all(Char::isDigit) &&
                        part.toIntOrNull()?.let { it in 0..255 } == true
                }
            }
            // 简单校验 IPv6 字面量，避免换行/控制字符注入 Header
            return trimmed.contains(':') &&
                trimmed.length in 2..45 &&
                trimmed.all { ch -> ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' || ch == ':' || ch == '.' }
        }
    }
}
