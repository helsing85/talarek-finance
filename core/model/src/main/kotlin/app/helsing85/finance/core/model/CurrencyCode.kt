package app.helsing85.finance.core.model

/** A three-letter uppercase currency code, such as `PLN`. The code's shape is checked, not its existence. */
@JvmInline
value class CurrencyCode(val value: String) {
    init {
        require(value.length == 3 && value.all { it in 'A'..'Z' }) {
            "A currency code must be three letters A-Z, got \"$value\""
        }
    }

    override fun toString(): String = value
}
