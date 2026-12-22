package org.kekrop.mail;

/**
 * The back-off schedule shared by a message's own retries and the pause of the whole sender
 * (MAIL-BACKOFF-1): the initial delay doubled for every further failure, capped at the maximum, for ever.
 */
final class MailBackoff {

    private MailBackoff() {}

    /**
     * The delay after the {@code failures}-th failure: {@code min(initial * 2^(failures-1), max)}.
     *
     * @param failures the number of failures so far, at least 1
     * @param initial  {@code mail.retry.initial-delay-seconds}, positive
     * @param max      {@code mail.retry.max-delay-seconds}, positive
     * @return the delay in seconds, between 1 and {@code max}
     */
    static long delaySeconds(int failures, int initial, int max) {
        if (failures < 1) {
            throw new IllegalArgumentException(
                    "The failure count of a back-off delay starts at 1 (MAIL-BACKOFF-1), got "
                            + failures
                            + ".");
        }
        if (initial < 1 || max < 1) {
            throw new IllegalArgumentException(
                    "The back-off delays must be positive (MAIL-BACKOFF-1), got initial "
                            + initial
                            + " and max "
                            + max
                            + ".");
        }
        // The loop stops once the cap is reached, so the value stays below 2 * max and cannot
        // overflow a long,
        // however large the failure count is.
        long delay = initial;
        for (int step = 1; step < failures && delay < max; step++) {
            delay *= 2;
        }
        return Math.min(delay, max);
    }
}
