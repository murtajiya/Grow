package com.example.domain.indicator

import com.example.domain.model.MovingAveragePeriod
import com.example.domain.model.MovingAverageType

/**
 * Packs 56 moving-average boolean signals per timeframe into a single 64-bit Long:
 * - Bits 0..6:   Close > EMA(5, 10, 20, 30, 50, 100, 200)
 * - Bits 7..13:  Close > SMA(5, 10, 20, 30, 50, 100, 200)
 * - Bits 14..34: EMA(fast) > EMA(slow) for all 21 pairs (i < j in 0..6)
 * - Bits 35..55: SMA(fast) > SMA(slow) for all 21 pairs (i < j in 0..6)
 * - Bit 56:      HAS_DATA flag
 */
object MovingAverageBitmask {
    private const val HAS_DATA_BIT = 56

    private fun pairOffset(fastIdx: Int, slowIdx: Int): Int {
        var offset = 0
        for (i in 0 until fastIdx) {
            offset += (6 - i)
        }
        return offset + (slowIdx - fastIdx - 1)
    }

    fun encode(
        close: Double,
        emas: List<Double?>,
        smas: List<Double?>
    ): Long {
        if (close <= 0.0) return 0L
        var mask = 1L shl HAS_DATA_BIT
        var anyValid = false

        for (i in 0..6) {
            val ema = emas.getOrNull(i)
            if (ema != null && ema > 0.0) {
                anyValid = true
                if (close > ema) mask = mask or (1L shl i)
            }
            val sma = smas.getOrNull(i)
            if (sma != null && sma > 0.0) {
                anyValid = true
                if (close > sma) mask = mask or (1L shl (7 + i))
            }
        }

        for (i in 0..5) {
            for (j in (i + 1)..6) {
                val pIdx = pairOffset(i, j)
                val emaFast = emas.getOrNull(i)
                val emaSlow = emas.getOrNull(j)
                if (emaFast != null && emaSlow != null && emaFast > 0.0 && emaSlow > 0.0 && emaFast > emaSlow) {
                    mask = mask or (1L shl (14 + pIdx))
                }
                val smaFast = smas.getOrNull(i)
                val smaSlow = smas.getOrNull(j)
                if (smaFast != null && smaSlow != null && smaFast > 0.0 && smaSlow > 0.0 && smaFast > smaSlow) {
                    mask = mask or (1L shl (35 + pIdx))
                }
            }
        }

        return if (anyValid) mask else 0L
    }

    fun hasData(mask: Long): Boolean = (mask and (1L shl HAS_DATA_BIT)) != 0L

    fun isCloseAbove(
        mask: Long,
        type: MovingAverageType,
        period: MovingAveragePeriod
    ): Boolean {
        if (!hasData(mask)) return false
        val base = if (type == MovingAverageType.EMA) 0 else 7
        return (mask and (1L shl (base + period.bitIndex))) != 0L
    }

    fun isFastAboveSlow(
        mask: Long,
        type: MovingAverageType,
        fast: MovingAveragePeriod,
        slow: MovingAveragePeriod
    ): Boolean {
        if (!hasData(mask) || fast.bitIndex >= slow.bitIndex) return false
        val base = if (type == MovingAverageType.EMA) 14 else 35
        val bit = base + pairOffset(fast.bitIndex, slow.bitIndex)
        return (mask and (1L shl bit)) != 0L
    }
}
