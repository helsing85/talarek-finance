package app.helsing85.finance.core.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SearchTextTest {
    @Test
    fun `folds case and diacritics, including the letters Unicode cannot decompose`() {
        assertThat(foldForSearch("ŁÓDŹ")).isEqualTo("lodz")
        assertThat(foldForSearch("Żółć gęślą jaźń")).isEqualTo("zolc gesla jazn")
        assertThat(foldForSearch("CAFÉ")).isEqualTo("cafe")
    }

    @Test
    fun `spaces around a colon do not matter`() {
        assertThat(foldForSearch("Food: Snacks")).isEqualTo("food:snacks")
        assertThat(foldForSearch("Food :Snacks")).isEqualTo("food:snacks")
    }
}
