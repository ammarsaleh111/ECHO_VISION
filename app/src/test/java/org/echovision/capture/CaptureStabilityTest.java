package org.echovision.capture;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CaptureStabilityTest {
    private final CaptureStability stability = new CaptureStability();
    private final double[] centered = {0.2, 0.15, 0.8, 0.15, 0.8, 0.85, 0.2, 0.85};

    @Test
    public void waitsForStableFrames() {
        assertFalse(stability.update(100, centered));
        assertFalse(stability.update(400, centered));
        assertFalse(stability.update(700, centered));
        assertTrue(stability.update(750, centered));
    }

    @Test
    public void movementRestartsHold() {
        assertFalse(stability.update(100, centered));
        assertFalse(stability.update(400, centered));
        double[] moved = centered.clone();
        moved[0] += 0.05;
        assertFalse(stability.update(700, moved));
        assertFalse(stability.update(750, moved));
    }

    @Test
    public void anOcclusionRestartsHold() {
        stability.update(100, centered);
        stability.update(400, centered);
        assertFalse(stability.update(500, null));
        assertFalse(stability.update(750, centered));
    }

    @Test
    public void aFrameGapRestartsHold() {
        stability.update(100, centered);
        stability.update(400, centered);
        assertFalse(stability.update(800, centered));
    }

    @Test
    public void explicitResetClearsPreviousReadiness() {
        stability.update(100, centered);
        stability.update(400, centered);
        stability.update(700, centered);
        assertTrue(stability.update(750, centered));
        stability.reset();
        assertFalse(stability.update(800, centered));
    }
}
