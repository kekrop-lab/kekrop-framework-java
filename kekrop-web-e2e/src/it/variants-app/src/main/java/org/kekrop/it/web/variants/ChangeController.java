package org.kekrop.it.web.variants;

import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.Post;
import org.kekrop.web.Route;

/** The routes of the sandbox: one body answered back as the union, and a list answered by the records it got. */
@Route("/changes")
public final class ChangeController {

    private ChangeController() {
    }

    /** {@code POST /changes}: applies the change and answers it back as a {@link Change}, written with its tag. */
    @Post
    public static @NotNull Change apply(@NotNull @Body Change body) {
        return body;
    }

    /** {@code POST /changes/batch}: answers the records the elements were bound to, in order, one per line. */
    @Post("/batch")
    public static @NotNull String batch(@NotNull @Body List<Change> body) {
        StringBuilder answer = new StringBuilder();
        for (Change change : body) {
            answer.append(change).append('\n');
        }
        return answer.toString();
    }
}
