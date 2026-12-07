package com.pockettape

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun extractsRawSolanaMint() {
        val jup = "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN"
        assertEquals(jup, MintExtractor.extract(jup))
    }

    @Test
    fun extractsMintFromSolscanAndDexScreenerUrls() {
        val bonk = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"
        assertEquals(bonk, MintExtractor.extract("https://solscan.io/token/$bonk"))
        assertEquals(bonk, MintExtractor.extract("https://dexscreener.com/solana/$bonk?ref=seeker"))
    }

    @Test
    fun extractsSplTokenFromSolanaPayQrPayload() {
        val jup = "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN"
        val recipient = "Ho5vmods3ZvjAegHJ8mZTnDa1zbp2Rw4HDNy8Ni2bjfU"
        val qr = "solana:$recipient?amount=10&spl-token=$jup&label=PocketTape"
        assertEquals(jup, MintExtractor.extract(qr))
    }

    @Test
    fun rejectsInvalidMintStrings() {
        assertNull(MintExtractor.extract("not-a-mint"))
        assertNull(MintExtractor.extract(""))
    }

    @Test
    fun evaluatesPriceAlertsCorrectly() {
        val above = PriceAlert("1", "SOL", "So11111111111111111111111111111111111111112", AlertDirection.ABOVE, 150.0)
        assertTrue(AlertEvaluator.isTriggered(above, 155.2))
        assertFalse(AlertEvaluator.isTriggered(above, 149.9))

        val below = PriceAlert("2", "JUP", "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN", AlertDirection.BELOW, 0.50)
        assertTrue(AlertEvaluator.isTriggered(below, 0.42))
        assertFalse(AlertEvaluator.isTriggered(below, 0.61))
    }

    @Test
    fun formatsUsdValuesCleanly() {
        assertEquals("$1.25M", Formatters.usd(1_250_000.0))
        assertEquals("$142.35", Formatters.usd(142.35))
        assertEquals("$0.0000123", Formatters.usd(0.0000123))
    }
}
