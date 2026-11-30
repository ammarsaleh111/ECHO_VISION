package org.echovision.capture;

enum Guidance {
    FIND_PAGE(R.string.find_page),
    LOW_LIGHT(R.string.low_light),
    TOO_FAR(R.string.too_far),
    TOO_CLOSE(R.string.too_close),
    MOVE_LEFT(R.string.move_left),
    MOVE_RIGHT(R.string.move_right),
    MOVE_UP(R.string.move_up),
    MOVE_DOWN(R.string.move_down),
    KEEP_LEVEL(R.string.keep_level),
    POSSIBLE_GLARE(R.string.possible_glare),
    HOLD_STEADY(R.string.hold_steady),
    READY(R.string.ready);

    final int message;

    Guidance(int message) {
        this.message = message;
    }
}
