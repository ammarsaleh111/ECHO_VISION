package org.echovision.capture;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

public class SpeechRunsTest {
    @Test public void keepsLeadingNumbersPunctuationAndBothScriptsInOrder() {
        String arabic = "١. المسافة: ";
        String english = "Distance 3 m. ";
        String closing = "ثم السرعة";
        String text = arabic + english + closing;
        List<SpeechRuns.Run> runs = SpeechRuns.split(text, "en");

        assertEquals(List.of("ar", "en", "ar"), runs.stream().map(SpeechRuns.Run::language).toList());
        assertEquals(List.of(arabic, english, closing),
                runs.stream().map(run -> text.substring(run.start(), run.end())).toList());
    }

    @Test public void usesTheInterfaceVoiceForNumbersOnly() {
        assertEquals(List.of(new SpeechRuns.Run(0, 5, "ar")), SpeechRuns.split("−12.5", "ar"));
    }
}
