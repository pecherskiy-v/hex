package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignatureTest {
    // The default comes from the interface's own words (string signature_default); this is the English one.
    private val default = "Sent from Hex RU"

    @Test fun theSignatureIsAppendedOnceOnItsOwnLine() {
        assertEquals("we ship friday\nSent from Hex RU",
            Signature.append("we ship friday", default, true))
        assertEquals("we ship friday\n\nSent from Hex RU",
            Signature.append("we ship friday\n", default, true))
    }
    @Test fun aSavedSignatureIsTrimmedBeforeItIsAppended() {
        assertEquals("hi\nSent from Hex RU", Signature.append("hi", "  Sent from Hex RU  ", true))
    }
    @Test fun offAppendsNothing() {
        assertNull(Signature.append("we ship friday", default, false))
    }
    @Test fun emptyTextAppendsNothing() {
        assertNull(Signature.append("", default, true))
        assertNull(Signature.append("   \n\t", default, true))
    }
    @Test fun anEmptyOrWhitespaceSignatureAppendsNothing() {
        assertNull(Signature.append("we ship friday", "", true))
        assertNull(Signature.append("we ship friday", "  \n\t ", true))
    }
    @Test fun textThatAlreadyEndsWithTheSignatureIsLeftAlone() {
        assertNull(Signature.append("we ship friday\nSent from Hex RU", default, true))
        assertNull(Signature.append("Sent from Hex RU", default, true))
        // A trailing space or newline after it still reads as signed.
        assertNull(Signature.append("we ship friday\nSent from Hex RU\n", default, true))
    }
    @Test fun aSignatureThatEndsALineOfProseIsStillAppended() {
        val signature = "Hex"
        assertEquals("I love Hex\nHex", Signature.append("I love Hex", signature, true))
        assertEquals("we ship friday, Hex\nHex", Signature.append("we ship friday, Hex", signature, true))
        assertEquals("Hex is the best\nHex", Signature.append("Hex is the best", signature, true))
    }
    @Test fun aSignatureAfterALineBreakIsLeftAlone() {
        for (text in listOf("we ship friday\nSent from Hex RU", "we ship friday\n  Sent from Hex RU",
            "we ship friday\r\nSent from Hex RU", "we ship friday\rSent from Hex RU", "\nSent from Hex RU")) {
            assertNull(text, Signature.append(text, default, true))
        }
    }
    @Test fun aSignatureMustBeOneLineOfAtMostTheLimit() {
        assertNull(Signature.textProblem(""))
        assertNull(Signature.textProblem("Sent from Hex RU"))
        assertEquals(Signature.Problem.Line, Signature.textProblem("two\nlines"))
        assertEquals(Signature.Problem.Line, Signature.textProblem("two\r\nlines"))
        assertNull(Signature.textProblem("x".repeat(Signature.MAX_CHARS)))
        assertEquals(Signature.Problem.Length, Signature.textProblem("x".repeat(Signature.MAX_CHARS + 1)))
        // Characters, not UTF-16 code units: an emoji counts once, as on macOS.
        assertNull(Signature.textProblem("\uD83D\uDE00".repeat(Signature.MAX_CHARS)))
        assertEquals(Signature.Problem.Length, Signature.textProblem("\uD83D\uDE00".repeat(Signature.MAX_CHARS + 1)))
    }
    @Test fun aSignatureRefusesLineAndControlCharacters() {
        for (text in listOf("a\u2028b", "a\u2029b", "a\u0085b", "a\tb", "a\u0007b", "a\u001bb")) {
            assertEquals(text, Signature.Problem.Line, Signature.textProblem(text))
        }
    }
    @Test fun aTextThatIsOnlyTheSignatureIsNotSignedAgain() {
        assertNull(Signature.append(default, default, true))
    }
    @Test fun theOldDefaultBecomesTheNewOneWhileAnythingElseStays() {
        // Nothing kept, or the old default kept by an edit that left it: the new default in the interface's own words.
        assertEquals("Отправлено из Hex RU", Signature.carried(null, "Отправлено из Hex RU"))
        assertEquals("Отправлено из Hex RU", Signature.carried(Signature.OLD_DEFAULT_TEXT, "Отправлено из Hex RU"))
        // A person's own signature stays, old or new default or not.
        assertEquals("-- Val", Signature.carried("-- Val", "Отправлено из Hex RU"))
        assertEquals("Sent from Hex RU", Signature.carried("Sent from Hex RU", "Отправлено из Hex RU"))
    }
}

// Spoken Numbers: Fluid Speech Pro and the network server write numbers in words; this writes them in digits, as the
// iPhone does. The cases are the iPhone's (ios/HEXMobileTests/TranscriptCleanupTests.swift) and sentences the models
// wrote on Hex's clips, each with what the iPhone's rules write.
class SpokenNumbersTest {
    private fun assertWritten(cases: List<Pair<String, String>>, terms: List<String> = emptyList()) {
        for ((heard, written) in cases) assertEquals(heard, written, SpokenNumbers.digits(heard, terms))
    }
    private fun assertAsSaid(cases: List<String>, terms: List<String> = emptyList()) {
        for (heard in cases) assertEquals(heard, heard, SpokenNumbers.digits(heard, terms))
    }

    @Test fun spokenNumbersBecomeDigits() {
        assertWritten(listOf(
            "Between five and ten minutes." to "Between 5 and 10 minutes.",
            "Two or three days." to "2 or 3 days.",
            "One to two hours." to "1 to 2 hours.",
            "Meet at seven fifteen pm." to "Meet at 7:15 pm.",
            "Seven oh five am." to "7:05 am.",
            "At five o'clock." to "At 5 o'clock.",
            "It's one mile away." to "It's 1 mile away.",
            "It costs one dollar." to "It costs \$1.",
            "Five million dollars." to "\$5 million.",
            "Two thousand and five." to "2005.",
            "May second." to "May 2nd.",
            "On the first of may." to "On the 1st of may.",
            "On September thirtieth." to "On September 30th.",
            "Five point five dollars." to "\$5.50.",
            "Call five five five, one two three, four five six seven." to "Call 555-123-4567.",
            "Built in nineteen oh five." to "Built in 1905.",
            "It's minus one." to "It's -1.",
            "Twenty-five people." to "25 people.",
            "Two hundred people." to "200 people.",
            "Three point five million." to "3.5 million.",
            "Twenty one guns." to "21 guns.",
            "Six feet." to "6 feet.",
            "A hundred and fifty people came." to "150 people came.",
            "About a hundred and twenty." to "About 120.",
            "It was a hundred and five degrees." to "It was 105 degrees.",
            "I gave a hundred and ten percent." to "I gave 110%.",
            "A thousand and one nights." to "1001 nights.",
            "One point twenty one gigawatts." to "1.21 gigawatts.",
            "Ten to fifteen percent." to "10 to 15%.",
            "Five to ten percent." to "5 to 10%.",
            "Fifty one percent." to "51%.",
            "One in ten people." to "1 in 10 people.",
            "Eight out of ten cats." to "8 out of 10 cats.",
            "Nine times out of ten." to "9 times out of 10.",
            "From zero to one hundred." to "From 0 to 100.",
            "She is five foot six." to "She is 5 foot 6.",
            "The code is oh four seven two." to "The code is 0472.",
            "My zip is nine oh two one oh." to "My zip is 90210.",
            "Area fifty one." to "Area 51.",
            "Apollo thirteen." to "Apollo 13.",
            "I shop at Forever Twenty One." to "I shop at Forever 21.",
            "iPhone seventeen pro." to "iPhone 17 pro.",
            "Windows eleven." to "Windows 11.",
            "Twenty people came." to "20 people came.",
        ))
    }
    /** The iPhone's 80 sentences said with numbers, as the faster model writes them in words (its other cases there
     * already have digits, which this leaves alone). */
    @Test fun eitherEnginesSentencesReadTheSame() {
        assertWritten(listOf(
            "The ratio is five point five." to "The ratio is 5.5.",
            "Set the opacity to zero point two." to "Set the opacity to 0.2.",
            "It weighs three point seven five kilos." to "It weighs 3.75 kilos.",
            "The rating went up to four point eight stars." to "The rating went up to 4.8 stars.",
            "I have two dogs and three cats." to "I have 2 dogs and 3 cats.",
            "Give me ten minutes." to "Give me 10 minutes.",
            "There were twenty five people at the party." to "There were 25 people at the party.",
            "Room three hundred and twelve is on the left." to "Room 312 is on the left.",
            "The town has fifteen thousand people." to "The town has 15,000 people.",
            "About one point two million people live there." to "About 1.2 million people live there.",
            "I walked eight thousand steps today." to "I walked 8000 steps today.",
            "She was born in nineteen ninety nine." to "She was born in 1999.",
            "The plan for twenty twenty six is ready." to "The plan for 2026 is ready.",
            "The battery is at twenty percent." to "The battery is at 20%.",
            "Sales grew by three point five percent." to "Sales grew by 3.5%.",
            "I'm one hundred percent sure." to "I'm 100% sure.",
            "It costs five dollars." to "It costs \$5.",
            "Can you lend me twenty bucks?" to "Can you lend me 20 bucks?",
            "The bill came to fifteen dollars and forty cents." to "The bill came to \$15.40.",
            "Wake me up at six AM to morrow." to "Wake me up at 6 AM to morrow.",
            "My birthday is november twenty second." to "My birthday is november 22nd.",
            "The deadline is March third." to "The deadline is March 3rd.",
            "We moved on the fourth of July." to "We moved on the 4th of July.",
            "My number is five five five one two three four five six seven." to "My number is 555-123-4567.",
            "The code is four seven two nine." to "The code is 4729.",
            "He's 6 foot two." to "He's 6 foot 2.",
            "He's six foot two." to "He's 6 foot 2.",
            "I ran ten miles yesterday." to "I ran 10 miles yesterday.",
            "It's seventy two degrees outside." to "It's 72 degrees outside.",
            "Add two cups of flour." to "Add 2 cups of flour.",
            "The screen is six point one inches." to "The screen is 6.1 inches.",
            "Update to IOS twenty seven point two." to "Update to IOS 27.2.",
            "It takes five to ten minutes." to "It takes 5 to 10 minutes.",
            "It's minus five degrees outside." to "It's -5 degrees outside.",
            "The balance is negative forty dollars." to "The balance is -\$40.",
            "Claude Opus five point five is out." to "Claude Opus 5.5 is out.",
            "It's about five point five." to "It's about 5.5.",
            "Five point five" to "5.5",
            "Sonnet four point five is cheaper." to "Sonnet 4.5 is cheaper.",
            "I need two more minutes." to "I need 2 more minutes.",
            "There are three things to fix." to "There are 3 things to fix.",
            "We have four options." to "We have 4 options.",
            "Wait five seconds." to "Wait 5 seconds.",
        ))
        // Left as said: kinds left for later, numbers already in digits, and a count ("Test one, two, three."),
        // which the iPhone writes in a step after this one.
        assertAsSaid(listOf(
            "About 1.2 million people live there.", "I'll be there at quarter past two.",
            "The train leaves at seven fifteen in the morning.", "The screen is 6.one inches.",
            "I'll be there in one. 5 hours.", "Two-thirds of the team agreed.", "The score was 3 to one.",
            "Test one, 2, 3.", "Test one, two, three.",
            "Can you check whether the 5.5 model is faster than the 4.5 one, and send me the numbers by 3.30?",
        ))
    }
    /** "one" alone, ordinals outside dates, fractions, and times, prices, ranges and scores without a marker or unit
     * stay as said for now, as do digits, names the engine capitalised and arithmetic. */
    @Test fun theRestStaysAsSaid() {
        assertAsSaid(listOf(
            "One of them is broken.", "No one came to the meeting.", "That's the one I wanted.",
            "For once, it worked.", "To be honest, I won the game.", "I want to go too.", "Give me a second.",
            "We'll go through them one by one.", "We need one more chair.", "Use half a cup of sugar.",
            "Two thirds of the team agreed.", "I'll be there in one and a half hours.",
            "She finished first in the race.", "This is the third time I've asked.", "Let's meet at three thirty.",
            "The app is four ninety nine a month.", "Lunch was twelve fifty.", "The score was three to one.",
            "Kids aged eight to twelve can join.", "I ate breakfast at eight.",
            "We shipped build one thirty this morning.", "I work nine to five.", "The five point plan.",
            "Back in the nineteen nineties.", "Just my two cents.", "Ten to five.", "One or two people came.",
            "We sold 2,400 units.", "The app is \$4.99 a month.", "Meet at 7:15.",
            "He lives on the twenty first floor.", "Have you tried GPT five yet?", "The deadline is march third.",
            "Two plus two equals four.", "Five, six, seven.", "Five five.", "It's a two-way street.",
            "Take a ten-minute break.", "Quarter past two.", "Twenty past six.", "Two of us went.",
            "Those two are fine.", "The train leaves at seven fifteen.", "Two dozen eggs.", "A hundred people.",
            "I love Twenty One Pilots.", "Use Eleven Labs for the voice.", "Ten Thousand Villages has nice gifts.",
            "I watched Fifty Shades of Grey.", "We saw Twelve Angry Men.", "I watch Sixty Minutes.",
            "Let's get Five Guys for lunch.", "We went to Six Flags.", "Ten minus five is five.",
            "Ten times two is twenty.", "Ten minus five.", "At one point two people left.", "Oh one more thing.",
            "A hundred percent.", "It cost a hundred dollars.", "It's a couple hundred bucks.",
            "A few thousand people came.", "A million reasons.", "Half a million people.",
            "Two to three hundred people.", "One or two hundred people.",
        ))
    }
    /** What the faster model wrote on Hex's clips. */
    @Test fun sentencesFromHexsClips() {
        assertWritten(listOf(
            "The ticket costs twenty five dollars, and parking is another eight dollars and fifty cents." to
                "The ticket costs \$25, and parking is another \$8.50.",
            "We need three chairs and twelve plates for the party." to "We need 3 chairs and 12 plates for the party.",
            "Call me at four o'clock about the twenty twenty four budget." to
                "Call me at 4 o'clock about the 2024 budget.",
            "About fifteen percent of the order shipped late." to "About 15% of the order shipped late.",
            "Her flight lands at six forty five PM on march third." to "Her flight lands at 6:45 PM on march third.",
        ))
        // A small number before anything but a plural noun or a unit stays a word, "march" in lower case isn't a month
        // (it could be the verb), and an ordinal outside a date stays too.
        assertAsSaid(listOf(
            "Let's meet at nine tomorrow morning.", "I'll meet you at the Hilton near Heathrow at nine.",
            "Her flight lands at 6:45 PM on march third.",
        ))
    }
    @Test fun customVocabularyStaysAsSaid() {
        assertAsSaid(listOf("let's get five guys for lunch"), listOf("Five Guys"))
        assertAsSaid(listOf("We love twenty one pilots."), listOf("Twenty One Pilots"))
        assertAsSaid(listOf("I got a gift at ten thousand villages."), listOf("Ten Thousand Villages"))
        assertAsSaid(listOf("I listen to nine inch nails."), listOf("Nine Inch Nails"))
        assertAsSaid(listOf("Let's grab dinner at five guys and twenty one pilots plays at nine."),
            listOf("Five Guys", "Twenty One Pilots"))
        // Without it the same words are a number, and only the term's own words stay.
        assertWritten(listOf("We love twenty one pilots." to "We love 21 pilots."))
        assertWritten(listOf("Five guys ordered twenty five burgers." to "Five guys ordered 25 burgers."),
            listOf("Five Guys"))
    }
    /** Nothing, only marks, a number cut off at the end, and long runs of number words: no exception, and the
     * iPhone's result. */
    @Test fun oddInputIsSafe() {
        assertWritten(listOf(
            "" to "",
            " " to " ",
            "\n" to "\n",
            "..." to "...",
            "?! , ." to "?! , .",
            "\"\"" to "\"\"",
            "\$" to "\$",
            "-" to "-",
            "—" to "—",
            "'" to "'",
            "a" to "a",
            "oh" to "oh",
            "point" to "point",
            "and" to "and",
            "the" to "the",
            "minus" to "minus",
            "negative" to "negative",
            "a hundred" to "a hundred",
            "a thousand and" to "a thousand and",
            "may" to "may",
            "the fourth" to "the fourth",
            "the fourth of" to "the fourth of",
            "five point" to "five point",
            "five point." to "five point.",
            "one two" to "one two",
            "nine one one" to "911",
            "five dollars and" to "\$5 and",
            "five dollars and forty" to "\$5 and 40",
            "between five and" to "between five and",
            "five to" to "five to",
            "five to ten" to "five to ten",
            "five foot" to "5 foot",
            "five per" to "five per",
            "seven fifteen" to "seven fifteen",
            "seven oh" to "seven oh",
            "seven oh five" to "705",
            "twenty-" to "20-",
            "-twenty-five-" to "-25-",
            "twenty--five" to "25",
            "1️⃣ two three" to "1️⃣ two three",
            "½ two three" to "½ two three",
            "Shopping list:\ntwo dogs" to "Shopping list:\n2 dogs",
            "nine hundred ninety nine trillion nine hundred ninety nine billion dollars" to "\$999,999,000,000,000",
        ))
        assertWritten(listOf(
            List(30) { "nine" }.joinToString(" ") to "9".repeat(30),
            (1..14).joinToString(" in ") { numbers[it - 1] } + " people" to
                (1..14).joinToString(" in ") + " people",
        ))
        // Runs of number words that could be read many ways stay as said: 30 of them in a row, and long chains.
        assertAsSaid(listOf(
            numbers.joinToString(" "),
            List(15) { "twenty one" }.joinToString(" "),
            List(15) { "one in" }.joinToString(" ") + " people",
        ))
    }
    private val numbers = ("one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen " +
        "sixteen seventeen eighteen nineteen twenty thirty forty fifty sixty seventy eighty ninety hundred thousand " +
        "million").split(" ")
}
