package com.autoledger.core.rules

import com.autoledger.core.model.CurrencyMinorUnit
import com.autoledger.core.rules.parser.AmountCurrencyParser
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.math.BigDecimal

class AmountCurrencyParserTest {

    @Test
    fun `parses zero-decimal currencies accurately without floating point`() {
        val jpy = AmountCurrencyParser.parseMoney("1,500", "JPY")
        assertThat(jpy).isNotNull()
        assertThat(jpy!!.currencyCode).isEqualTo("JPY")
        assertThat(jpy.minorUnits).isEqualTo(1500L)
        assertThat(CurrencyMinorUnit.toBigDecimal(jpy.minorUnits, "JPY")).isEqualTo(BigDecimal("1500"))

        val twd = AmountCurrencyParser.parseMoney("350", "NT$")
        assertThat(twd!!.currencyCode).isEqualTo("TWD")
        assertThat(twd.minorUnits).isEqualTo(350L)
    }

    @Test
    fun `parses European comma decimal and dot thousands formats`() {
        val eurLarge = AmountCurrencyParser.parseMoney("1.234,56", "EUR")
        assertThat(eurLarge!!.currencyCode).isEqualTo("EUR")
        assertThat(eurLarge.minorUnits).isEqualTo(123456L)

        val eurSmall = AmountCurrencyParser.parseMoney("28,99", "€")
        assertThat(eurSmall!!.currencyCode).isEqualTo("EUR")
        assertThat(eurSmall.minorUnits).isEqualTo(2899L)
    }

    @Test
    fun `disambiguates dollar and yen symbols by context and issuer country`() {
        val sgdFromContext = AmountCurrencyParser.resolveCurrency(
            rawCurrencyToken = "$",
            fullText = "Spent $28.99 at GOOGLE SINGAPORE SGP",
            issuerCountryCode = "CN",
        )
        assertThat(sgdFromContext).isEqualTo("SGD")

        val hkdFromIssuer = AmountCurrencyParser.resolveCurrency(
            rawCurrencyToken = "$",
            fullText = "Spent $50.00 at CAFE",
            issuerCountryCode = "HK",
        )
        assertThat(hkdFromIssuer).isEqualTo("HKD")

        val jpyFromKana = AmountCurrencyParser.resolveCurrency(
            rawCurrencyToken = "¥",
            fullText = "コンビニ ¥850",
            issuerCountryCode = "CN",
        )
        assertThat(jpyFromKana).isEqualTo("JPY")

        val cnyDefault = AmountCurrencyParser.resolveCurrency(
            rawCurrencyToken = "¥",
            fullText = "微信支付 ¥38.00",
            issuerCountryCode = "CN",
        )
        assertThat(cnyDefault).isEqualTo("CNY")
    }
}
