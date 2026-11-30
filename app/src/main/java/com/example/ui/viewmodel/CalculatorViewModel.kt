package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.example.domain.indicator.BrokerageCalculator
import com.example.domain.model.BrokerageBreakdown
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

data class CalculatorUiState(
    val selectedSymbol: String? = null,
    val quantityInput: String = "50",
    val entryPriceInput: String = "1350.00",
    val targetPriceInput: String = "1377.00",
    val stopLossInput: String = "1336.50",
    val isIntraday: Boolean = true,
    val isShortSell: Boolean = false,
    val breakdown: BrokerageBreakdown = BrokerageCalculator.calculate(
        quantity = 50,
        buyPrice = 1350.0,
        sellPrice = 1377.0,
        stopLossPrice = 1336.5,
        isIntraday = true,
        isShortSell = false
    )
)

class CalculatorViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(CalculatorUiState())
    val uiState: StateFlow<CalculatorUiState> = _uiState.asStateFlow()

    fun prefillStock(symbol: String?, entryPrice: Double?) {
        if (symbol == null || entryPrice == null || entryPrice <= 0.0) return
        val target = ((entryPrice * 1.02) * 100).roundToInt() / 100.0
        val stopLoss = ((entryPrice * 0.99) * 100).roundToInt() / 100.0
        _uiState.update { state ->
            val updated = state.copy(
                selectedSymbol = symbol.removeSuffix(".NS"),
                entryPriceInput = String.format("%.2f", entryPrice),
                targetPriceInput = String.format("%.2f", target),
                stopLossInput = String.format("%.2f", stopLoss),
                isShortSell = false
            )
            recalculate(updated)
        }
    }

    fun updateQuantity(input: String) {
        val filtered = input.filter { it.isDigit() }.take(7)
        _uiState.update { recalculate(it.copy(quantityInput = filtered)) }
    }

    fun updateEntryPrice(input: String) {
        val filtered = sanitizeDecimal(input)
        _uiState.update { recalculate(it.copy(entryPriceInput = filtered)) }
    }

    fun updateTargetPrice(input: String) {
        val filtered = sanitizeDecimal(input)
        _uiState.update { recalculate(it.copy(targetPriceInput = filtered)) }
    }

    fun updateStopLoss(input: String) {
        val filtered = sanitizeDecimal(input)
        _uiState.update { recalculate(it.copy(stopLossInput = filtered)) }
    }

    fun setIntraday(isIntraday: Boolean) {
        _uiState.update { recalculate(it.copy(isIntraday = isIntraday)) }
    }

    fun setShortSell(isShortSell: Boolean) {
        _uiState.update { state ->
            val entry = state.entryPriceInput.toDoubleOrNull() ?: 1000.0
            val target = if (isShortSell) entry * 0.98 else entry * 1.02
            val sl = if (isShortSell) entry * 1.01 else entry * 0.99
            recalculate(
                state.copy(
                    isShortSell = isShortSell,
                    targetPriceInput = String.format("%.2f", target),
                    stopLossInput = String.format("%.2f", sl)
                )
            )
        }
    }

    private fun recalculate(state: CalculatorUiState): CalculatorUiState {
        val qty = state.quantityInput.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val entry = state.entryPriceInput.toDoubleOrNull()?.coerceAtLeast(0.05) ?: 0.05
        val target = state.targetPriceInput.toDoubleOrNull()?.coerceAtLeast(0.05) ?: entry
        val sl = state.stopLossInput.toDoubleOrNull()?.coerceAtLeast(0.05) ?: entry

        val buy = if (state.isShortSell) target else entry
        val sell = if (state.isShortSell) entry else target

        return state.copy(
            breakdown = BrokerageCalculator.calculate(
                quantity = qty,
                buyPrice = buy,
                sellPrice = sell,
                stopLossPrice = sl,
                isIntraday = state.isIntraday,
                isShortSell = state.isShortSell
            )
        )
    }

    private fun sanitizeDecimal(input: String): String {
        var dotSeen = false
        return buildString {
            for (ch in input) {
                if (ch.isDigit()) {
                    append(ch)
                } else if (ch == '.' && !dotSeen) {
                    dotSeen = true
                    append(ch)
                }
            }
        }.take(10)
    }
}
