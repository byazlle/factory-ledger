package com.factory.ledger

import kotlin.math.abs
import kotlin.math.round

private fun groupThousands(s: String): String {
    val sb = StringBuilder()
    val n = s.length
    for (i in 0 until n) {
        if (i > 0 && (n - i) % 3 == 0) sb.append(',')
        sb.append(s[i])
    }
    return sb.toString()
}

/** 金额：两位小数，不带千分位（等宽数字展示用） */
fun money(v: Double): String {
    val neg = v < 0
    val cents = round(abs(v) * 100).toLong()
    val whole = cents / 100
    val frac = (cents % 100).toString().padStart(2, '0')
    return (if (neg && cents != 0L) "-" else "") + "$whole.$frac"
}

/** 金额：两位小数 + 千分位 */
fun moneyC(v: Double): String {
    val neg = v < 0
    val cents = round(abs(v) * 100).toLong()
    val whole = groupThousands((cents / 100).toString())
    val frac = (cents % 100).toString().padStart(2, '0')
    return (if (neg && cents != 0L) "-" else "") + "$whole.$frac"
}
