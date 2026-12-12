package app.helsing85.finance.core.model

/** A currency and the number of decimal places of its minor unit: 2 for PLN, 0 for JPY, 3 for KWD. */
data class Currency(val code: CurrencyCode, val exponent: Int) {
    init {
        require(exponent in 0..MAX_EXPONENT) { "Exponent of $code must be 0..$MAX_EXPONENT, got $exponent" }
    }

    companion object {
        const val MAX_EXPONENT = 4
    }
}
