package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Test

/** The <unk> token's own reading: pairs become quotes around what they stand for, single ones go away. */
class UnknownTokensTest {
    @Test fun aPairBecomesQuotesInTheTextSScript() {
        assertEquals("скажи «Ночь» вслух", UnknownTokens.quotes("скажи <unk>Ночь<unk> вслух"))
        // English text takes its own quotes.
        assertEquals("say “Night” out loud", UnknownTokens.quotes("say <unk>Night<unk> out loud"))
    }

    @Test fun aLoneTokenGoesAwayWithItsSpaces() {
        assertEquals("скажи вслух", UnknownTokens.quotes("скажи <unk> вслух"))
        assertEquals("say it", UnknownTokens.quotes("<unk> say it"))
        assertEquals("say it", UnknownTokens.quotes("say it <unk>"))
        // An odd count leaves the last one dropped, the pairs before it read as quotes.
        assertEquals("скажи «Ночь» и «День» вслух",
            UnknownTokens.quotes("скажи <unk>Ночь<unk> и <unk>День<unk> <unk>вслух"))
    }

    @Test fun severalPairsOnALineEachQuoteTheirOwn() {
        assertEquals("«Ночь» и «День», «Метель»",
            UnknownTokens.quotes("<unk>Ночь<unk> и <unk>День<unk>, <unk>Метель<unk>"))
        assertEquals("“one” “two” “three”", UnknownTokens.quotes("<unk>one<unk> <unk>two<unk> <unk>three<unk>"))
    }

    @Test fun nothingSitsInsideTheQuotesAndEachLineReadsAlone() {
        // A space between a quote and what it quotes goes, never added around the words outside.
        assertEquals("скажи «Ночь» вслух", UnknownTokens.quotes("скажи <unk> Ночь <unk> вслух"))
        assertEquals("say “Night” out loud", UnknownTokens.quotes("say <unk> Night <unk> out loud"))
        // A pair on one line never reaches across a line break to one on the next.
        assertEquals("скажи «Ночь»\nвслух", UnknownTokens.quotes("скажи <unk>Ночь<unk>\nвслух"))
        assertEquals("say\nit", UnknownTokens.quotes("say <unk>\nit <unk>"))
        // Text without the token is left as it is.
        assertEquals("просто слова", UnknownTokens.quotes("просто слова"))
    }
}
