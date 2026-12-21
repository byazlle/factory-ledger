package com.factory.ledger

/**
 * iOS 端需要 Swift 侧实现的原生能力（录音、系统听写、文件选择、基础路径）。
 * 为避免 Kotlin 回调参数跨语言桥接的复杂度，所有异步结果统一回调本文件顶层的 iosXxx 函数。
 */
interface IosNative {
    fun toast(msg: String)
    fun postToMain(block: () -> Unit)
    fun filesDir(): String
    fun audioStart(): Boolean
    fun audioStop(): FloatArray
    fun hasMicPermission(): Boolean
    fun requestMicPermission()
    fun systemAsrAvailable(): Boolean
    fun systemAsrStart()
    fun systemAsrStop()
    fun systemAsrCancel()
    fun pickFile()
    fun saveFile(fileName: String, mime: String, base64: String)
    fun http(method: String, url: String, headers: Map<String, String>, body: String?, connectTimeoutMs: Int, readTimeoutMs: Int): HttpResult
    fun localIps(): List<String>
}
