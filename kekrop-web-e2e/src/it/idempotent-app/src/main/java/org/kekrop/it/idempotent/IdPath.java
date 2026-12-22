package org.kekrop.it.idempotent;

import org.kekrop.web.PathGroup;

@PathGroup
public interface IdPath {

    long id();
}
