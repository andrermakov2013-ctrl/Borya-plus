package dev.boryaplus.data;

/** Shared normalization rules for the minimum resource alert threshold. */
final class ResourceThresholdRules {
    static final int MINIMUM = 15;
    static final int MAXIMUM = 100_000;

    private ResourceThresholdRules() {
    }

    static int normalize(int value) {
        return Math.max(MINIMUM, Math.min(MAXIMUM, value));
    }
}
