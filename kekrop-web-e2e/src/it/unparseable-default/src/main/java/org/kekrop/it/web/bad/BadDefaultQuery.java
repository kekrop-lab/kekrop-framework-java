package org.kekrop.it.web.bad;

import org.kekrop.web.Query;
import org.kekrop.web.QueryGroup;

/**
 * Deliberately broken fixture: {@code def = "abc"} cannot parse into {@code int} — a
 * build-time ERROR ({@code Query}'s own Javadoc: "{@code def = "abc"} on an {@code int}-returning
 * method is a build error").
 */
@QueryGroup
public interface BadDefaultQuery {

    @Query(def = "abc")
    int limit();
}
