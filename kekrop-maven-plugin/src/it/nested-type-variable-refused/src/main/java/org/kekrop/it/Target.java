package org.kekrop.it;

import org.kekrop.logger.Loggable;

public class Target<T extends Number> {

    public class Node {

        public T value;

        @Loggable
        public T current() {
            return value;
        }
    }
}
