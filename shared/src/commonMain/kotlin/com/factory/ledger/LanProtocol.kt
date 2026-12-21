package com.factory.ledger

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString

@Serializable
data class LanInfo(
    val app: String = "factory-ledger",
    val proto: Int = 1,
    val salt: String = "",
    val device: String = ""
)

@Serializable
data class LanAck(val ok: Boolean = true, val message: String = "")

/** 局域网对账鉴权：密码不传输；以密码 + 会话盐派生密钥，对每个请求做 HMAC-SHA256 签名 */
object LanAuth {
    const val HEADER_TS = "X-Ledger-Ts"
    const val HEADER_NONCE = "X-Ledger-Nonce"
    const val HEADER_SIG = "X-Ledger-Sig"
    const val DEVICE_NAME = "factory-ledger-device"
    const val DEFAULT_PORT = 47821

    fun deriveKey(password: String, salt: String): String = sha256Hex("$password:$salt")

    fun sign(key: String, method: String, path: String, ts: String, nonce: String, body: String): String =
        hmacSha256Hex(key, "$method\n$path\n$ts\n$nonce\n${sha256Hex(body)}")

    fun signedHeaders(password: String, salt: String, method: String, path: String, body: String, nowMs: Long, nonce: String): Map<String, String> {
        val key = deriveKey(password, salt)
        val ts = nowMs.toString()
        return mapOf(
            HEADER_TS to ts,
            HEADER_NONCE to nonce,
            HEADER_SIG to sign(key, method, path, ts, nonce, body)
        )
    }
}

class LanClientException(message: String) : Exception(message)

/** 局域网对账客户端（纯 HTTP 文本交互，三端共用） */
object LanClient {

    fun normalizeAddress(raw: String): String {
        var s = raw.trim()
        if (s.startsWith("http://")) s = s.removePrefix("http://")
        if (s.startsWith("https://")) s = s.removePrefix("https://")
        s = s.trimEnd('/')
        if (s.isEmpty()) throw LanClientException("请填写主机地址")
        if (!s.contains(":")) s = "$s:${LanAuth.DEFAULT_PORT}"
        return s
    }

    fun fetchInfo(p: Platform, address: String, timeoutMs: Int = 5000): LanInfo {
        val base = normalizeAddress(address)
        val res = p.http("GET", "http://$base/api/info", emptyMap(), null, timeoutMs, timeoutMs)
        if (res.code != 200) throw LanClientException("连接失败（${res.code}），请确认对方已开启共享且在同一局域网")
        return try {
            AppJson.decodeFromString<LanInfo>(res.bodyText)
        } catch (e: Throwable) {
            throw LanClientException("对方响应异常，不是同一款账本")
        }
    }

    fun pull(p: Platform, address: String, password: String): BackupEnvelope {
        val base = normalizeAddress(address)
        val info = fetchInfo(p, address)
        val body = ""
        val headers = LanAuth.signedHeaders(password, info.salt, "POST", "/api/pull", body, p.nowMillis(), newId())
        val res = p.http("POST", "http://$base/api/pull", headers, body, 8000, 60000)
        when (res.code) {
            200 -> {}
            401 -> throw LanClientException("密码不正确")
            403 -> throw LanClientException("对方拒绝访问")
            else -> throw LanClientException("拉取失败（${res.code}）")
        }
        return try {
            AppJson.decodeFromString<BackupEnvelope>(res.bodyText)
        } catch (e: Throwable) {
            throw LanClientException("账本数据无法解析")
        }
    }

    fun push(p: Platform, address: String, password: String, bundleJson: String): String {
        val base = normalizeAddress(address)
        val info = fetchInfo(p, address)
        val headers = LanAuth.signedHeaders(password, info.salt, "POST", "/api/push", bundleJson, p.nowMillis(), newId())
        val res = p.http("POST", "http://$base/api/push", headers, bundleJson, 8000, 60000)
        return when (res.code) {
            200 -> {
                try { AppJson.decodeFromString<LanAck>(res.bodyText).message } catch (e: Throwable) { "已发送到对方待审核" }
            }
            401 -> throw LanClientException("密码不正确")
            else -> throw LanClientException("回写失败（${res.code}）")
        }
    }
}
