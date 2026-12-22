/**
 * The durable Idempotency-Key store: {@link org.kekrop.web.idempotency.KekropIdempotencyStore} claims a key,
 * replays a stored {@link org.kekrop.web.idempotency.IdempotentResponse} or runs the route, in one joinable
 * transaction; {@link org.kekrop.web.idempotency.KekropIdempotencyJobRegistrar} contributes the expiry
 * cleanup job and {@link org.kekrop.web.idempotency.KekropIdempotencyModule} creates the table at startup.
 */
package org.kekrop.web.idempotency;
