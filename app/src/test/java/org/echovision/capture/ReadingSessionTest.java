package org.echovision.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

public class ReadingSessionTest {
    @Test
    public void englishAndArabicHalvesRunInTheirOwnReadingOrder() {
        for (String text : List.of("Distance", "المسافة")) {
            List<DocumentPage.Line> shuffled = List.of(
                    line(text + " R1", .58, .20, .92, .24, 99),
                    line(text + " L1", .08, .20, .42, .24, 99),
                    line(text + " R2", .58, .28, .92, .32, 99),
                    line(text + " L2", .08, .28, .42, .32, 99),
                    line(text + " R3", .58, .36, .92, .40, 99),
                    line(text + " L3", .08, .36, .42, .40, 99));
            DocumentPage page = DocumentPage.fromLines(shuffled);
            String label = page.rtl() ? "R" : "L";
            assertEquals(text + " " + label + "3", page.blocks().get(2).literal());
        }
    }

    @Test
    public void distinguishesKindsAndGroupsTableCells() {
        DocumentPage page = DocumentPage.fromLines(List.of(
                line("Waves and motion", .08, .10, .72, .20, 99),
                line("Time | Distance", .08, .23, .50, .27, 99),
                line("2 | 4", .08, .29, .50, .33, 99),
                line("v = d / t", .08, .37, .50, .41, 92),
                line("2H₂ + O₂ → 2H₂O", .08, .47, .50, .51, 75)));
        assertEquals(DocumentPage.Kind.TITLE, page.blocks().get(0).kind());
        assertEquals(List.of(List.of("Time", "Distance"), List.of("2", "4")),
                page.blocks().get(1).cells());
        assertEquals(DocumentPage.Kind.EQUATION, page.blocks().get(2).kind());
        assertEquals(DocumentPage.Kind.REACTION, page.blocks().get(3).kind());
        assertFalse(page.blocks().get(3).readable());
    }

    @Test
    public void navigationKeepsStableBlockAcrossVisualUpdates() {
        ReadingSession session = new ReadingSession();
        DocumentPage original = DocumentPage.fromLines(List.of(line("Text A", .1, .1, .5, .2, 94)));
        assertTrue(session.append(original));
        assertTrue(session.move(ReadingSession.Move.NEXT));
        var originalBlock = session.block();
        var graph = new DocumentPage.Block(2, DocumentPage.Kind.GRAPH, "Visible trend",
                originalBlock.box(), 60, "en", 0, List.of());
        session.replace(0, new DocumentPage(false, List.of(graph, originalBlock)));
        assertEquals(originalBlock, session.block());
        assertTrue(session.move(ReadingSession.Move.PREVIOUS));
        assertEquals(graph, session.block());
    }

    @Test
    public void searchesAcrossPagesOnlyWhenRequestedAndAbstainsOnTies() {
        ReadingSession session = new ReadingSession();
        assertTrue(session.append(DocumentPage.fromLines(List.of(
                line("Metals conduct heat", .1, .1, .5, .2, 99)))));
        assertTrue(session.append(DocumentPage.fromLines(List.of(
                line("The wave travels", .1, .1, .5, .2, 95)))));
        assertNull(session.findEvidence("Tell me about metals", false));
        assertEquals(1, session.findEvidence("Tell me about metals", true).page());
        assertTrue(session.append(DocumentPage.fromLines(List.of(
                line("Metals expand", .1, .1, .5, .2, 97)))));
        assertNull(session.findEvidence("Tell me about metals", true));
    }

    @Test
    public void speaksGroupingAndCaseWithoutMutatingLiteral() {
        assertEquals("v equals open parenthesis d divided by t close parenthesis",
                Notation.speak("v=(d/t)", false, false));
        assertTrue(Notation.speak("NaCl", false, true).contains("capital N lowercase a"));
        assertTrue(Notation.speak("H₂ → O₂", true, true).contains("رقم سفلي 2"));
    }

    private static DocumentPage.Line line(String text, double left, double top, double right,
            double bottom, float confidence) {
        return new DocumentPage.Line(text, new DocumentPage.Box(left, top, right, bottom), confidence);
    }
}
