package org.echovision.capture;

final class CaptureStability {
    private static final long HOLD_MS = 650;
    private static final long MAX_FRAME_GAP_MS = 350;
    private static final double MAX_CORNER_SHIFT = 0.035;
    private long since;
    private long previousTime;
    private double[] anchor;

    boolean update(long now, double[] corners) {
        if (corners == null) {
            reset();
            return false;
        }
        if (anchor == null || now - previousTime > MAX_FRAME_GAP_MS || hasMoved(corners)) {
            anchor = corners.clone();
            since = now;
        }
        previousTime = now;
        return now - since >= HOLD_MS;
    }

    void reset() {
        anchor = null;
    }

    private boolean hasMoved(double[] corners) {
        for (int i = 0; i < corners.length; i += 2) {
            if (Math.hypot(corners[i] - anchor[i], corners[i + 1] - anchor[i + 1])
                    > MAX_CORNER_SHIFT) {
                return true;
            }
        }
        return false;
    }
}
