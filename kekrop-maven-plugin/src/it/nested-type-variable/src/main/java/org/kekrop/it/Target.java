package org.kekrop.it;

import org.kekrop.logger.Loggable;

public class Target<T extends Number> {

    public class Node {

        public T value;

        public Node(T value) {
            this.value = value;
        }

        public T get() {
            return value;
        }

        @Loggable
        public String describe() {
            return "node " + get();
        }
    }

    /** Names its sibling inner classes: a field, an abstract method and a superclass. */
    public class Link {

        public Link next;

        public Node node;

        @Loggable
        public String kind() {
            return "link";
        }
    }

    public abstract class Chain {

        public abstract Link head();
    }

    public class Tail extends Link {

        @Loggable
        public String end() {
            return "tail";
        }
    }

    public static <U extends CharSequence> String local(U input) {
        class Local {

            @Loggable
            String show() {
                return "local " + input;
            }
        }
        return new Local().show();
    }

    public static <U> String anonymous(U input) {
        return new Object() {
            U kept = input;

            @Loggable
            String show() {
                return "anonymous " + kept;
            }
        }.show();
    }
}
