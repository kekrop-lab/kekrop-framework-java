package org.kekrop.it.web;

import org.kekrop.web.PathGroup;

/**
 * Path-parameter group for {@code /items/{id}}: binds the single {@code {id}} path template
 * segment to a {@code long}.
 */
@PathGroup
public interface IdPath {

    long id();
}
