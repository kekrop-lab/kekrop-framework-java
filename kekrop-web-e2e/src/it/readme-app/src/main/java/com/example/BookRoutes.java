package com.example;

import org.kekrop.database.core.KekropDatabase;
import org.kekrop.web.Get;
import org.kekrop.web.KekropNotFoundException;
import org.kekrop.web.Route;

@Route("/books")                                  // GET /books/42  ->  {"id":42,"title":"Dune"}
public final class BookRoutes {
    @Get("/{id}")
    public static BookView one(BookPath path) throws KekropNotFoundException {
        Book book = KekropDatabase.get().table(Book.class).get(path.id())
                .orElseThrow(() -> new KekropNotFoundException("No such book"));
        return new BookView(book.id(), book.title);
    }
}
