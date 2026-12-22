package org.kekrop.it;

import org.kekrop.logger.Loggable;

/**
 * Acceptance-sandbox subject for the helper-name clash: {@code work()} is {@code @Loggable}, so the handler
 * relocates its body onto {@code work$original()}, which this class already declares with the same
 * (empty) parameter list.
 */
public class Target {

    @Loggable
    public void work() {
        // original body
    }

    public void work$original() {
        // pre-existing method that occupies the helper name
    }
}
