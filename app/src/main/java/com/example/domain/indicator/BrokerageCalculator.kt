package com.example.domain.indicator

import com.example.domain.model.BrokerageBreakdown
import kotlin.math.abs
import kotlin.math.min

/**
 * Computes Indian NSE Equity Intraday (MIS) & Delivery (CNC) margin, brokerage,
 * STT, exchange transaction charges, SEBI fee, stamp duty, GST, and breakeven.
 * Fee structure aligned with standard Indian discount brokerages (e.g., Groww/Zerodha).
 */
object BrokerageCalculator {

    fun calculate(
        quantity: Int,
        buyPrice: Double,
        sellPrice: Double,
        stopLossPrice: Double,
        isIntraday: Boolean,
        isShortSell: Boolean
    ): BrokerageBreakdown {
        val qty = quantity.coerceAtLeast(1)
        val entry = if (isShortSell) sellPrice else buyPrice
        val exit = if (isShortSell) buyPrice else sellPrice
        val buyVal = qty * buyPrice
        val sellVal = qty * sellPrice
        val turnover = buyVal + sellVal

        val leverage = if (isIntraday) 5.0 else 1.0
        val requiredMargin = (qty * entry) / leverage

        // Standard discount broker equity fee: flat ₹20 or 0.05% (whichever is lower, min ₹5) per executed order
        val buyBrokerage = min(20.0, buyVal * 0.0005).coerceAtLeast(if (buyVal > 0) 2.0 else 0.0)
        val sellBrokerage = min(20.0, sellVal * 0.0005).coerceAtLeast(if (sellVal > 0) 2.0 else 0.0)
        val brokerage = buyBrokerage + sellBrokerage

        // STT: 0.025% on sell side for intraday, 0.1% on both sides for delivery
        val stt = if (isIntraday) {
            sellVal * 0.00025
        } else {
            turnover * 0.001
        }

        // NSE Exchange Transaction Charge: 0.00297% on turnover
        val exchangeTxnCharge = turnover * 0.0000297

        // SEBI turnover charges: ₹10 per crore = 0.0001%
        val sebiCharges = turnover * 0.000001

        // Stamp Duty: 0.003% on buy side for intraday, 0.015% on buy side for delivery
        val stampDuty = if (isIntraday) buyVal * 0.00003 else buyVal * 0.00015

        // GST: 18% on (brokerage + exchange transaction charge + SEBI charges)
        val gst = (brokerage + exchangeTxnCharge + sebiCharges) * 0.18

        val totalCharges = brokerage + stt + exchangeTxnCharge + sebiCharges + stampDuty + gst

        val grossPnl = if (isShortSell) {
            (entry - exit) * qty
        } else {
            (exit - entry) * qty
        }
        val netPnl = grossPnl - totalCharges
        val breakevenDelta = totalCharges / qty
        val breakevenPrice = if (isShortSell) entry - breakevenDelta else entry + breakevenDelta

        val slDiff = if (isShortSell) {
            (stopLossPrice - entry)
        } else {
            (entry - stopLossPrice)
        }
        val stopLossPnl = -(abs(slDiff) * qty + totalCharges)
        val reward = abs(exit - entry) * qty
        val risk = (abs(slDiff) * qty).coerceAtLeast(0.01)
        val riskReward = reward / risk

        return BrokerageBreakdown(
            turnover = turnover,
            requiredMargin = requiredMargin,
            leverageMultiplier = leverage,
            brokerage = brokerage,
            stt = stt,
            exchangeTxnCharge = exchangeTxnCharge,
            sebiCharges = sebiCharges,
            stampDuty = stampDuty,
            gst = gst,
            totalCharges = totalCharges,
            breakevenPrice = breakevenPrice,
            grossPnl = grossPnl,
            netPnl = netPnl,
            stopLossPnl = stopLossPnl,
            riskRewardRatio = riskReward
        )
    }
}
