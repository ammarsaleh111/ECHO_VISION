package org.echovision.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

public class NotationTest {
    @Test public void flagsOnlyTheLowConfidenceGlyphWhenResultsAlign() {
        String text = "a = −2.5 m";
        var evidence = Notation.align(text, List.of(
                new Notation.Glyph("a", 98), new Notation.Glyph("=", 99), new Notation.Glyph("−", 53),
                new Notation.Glyph("2", 98), new Notation.Glyph(".", 99), new Notation.Glyph("5", 99),
                new Notation.Glyph("m", 97)));

        assertEquals("a = [Uncertain: minus] 2.5 m", Notation.review(text, evidence, 92, false, false));
        assertEquals("lowercase a. equals. Uncertain: minus. 2. decimal point. 5. lowercase m",
                Notation.review(text, evidence, 92, false, true));
    }

    @Test public void preservesLetterXAndNamesSubscriptsAndCharges() {
        var unavailable = Notation.Evidence.UNAVAILABLE;
        String notation = Notation.review("F = m x a", unavailable, 98, false, true);
        assertTrue(notation.contains("Uncertain: lowercase x"));
        assertFalse(Notation.review("y = x + 1", unavailable, 99, false, true).contains("Uncertain"));
        assertFalse(Notation.review("F = m x a", Notation.Evidence.EMBEDDED, 100, false, true)
                .contains("Uncertain"));
        assertTrue(Notation.review("SO₄²⁻", unavailable, 99, false, true)
                .contains("subscript 4. superscript 2. superscript minus"));
    }

    @Test public void refusesToAttachAConfidenceToADifferentGlyph() {
        assertFalse(Notation.align("m × a", List.of(
                new Notation.Glyph("m", 99), new Notation.Glyph("x", 99),
                new Notation.Glyph("a", 99))).available());
    }
}
