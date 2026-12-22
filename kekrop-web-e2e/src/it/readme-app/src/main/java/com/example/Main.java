package com.example;

import org.kekrop.lifecycle.KekropLifecycle;

public final class Main {

    public static void main(String[] args) {
        KekropLifecycle.start();     // starts every Kekrop module on the classpath: the database, the web server, ...
        Book book = new Book();      // something to read: one book on every start
        book.title = "Dune";
        book.save();                 // INSERT; the database assigns the id
    }
}
