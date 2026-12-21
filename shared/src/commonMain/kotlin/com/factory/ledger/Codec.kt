package com.factory.ledger

import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString

fun b64EncodeText(s: String): String = s.encodeUtf8().base64()

fun b64DecodeText(b64: String): String? = b64.decodeBase64()?.utf8()

fun sha256Hex(text: String): String = text.encodeUtf8().sha256().hex()

fun sha256HexOfBase64(base64: String): String =
    (base64.decodeBase64() ?: "".encodeUtf8()).sha256().hex()

fun hmacSha256Hex(key: String, data: String): String =
    data.encodeUtf8().hmacSha256(key.encodeUtf8()).hex()

/** 取短哈希，做内容指纹用 */
fun shortHash(s: String): String = sha256Hex(s).take(16)

fun b64EncodeBytes(bytes: ByteArray): String = bytes.toByteString().base64()

fun b64ToBytes(b64: String): ByteArray? = b64.decodeBase64()?.toByteArray()
