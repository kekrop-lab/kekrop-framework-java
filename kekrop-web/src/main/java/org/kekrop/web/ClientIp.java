package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a route handler method's parameter as bound to the request's resolved client address
 * ({@code WEB-CLIENTIP-1}; trusted-proxy resolution).
 *
 * <p>The address is the socket peer address unless the peer is named in {@code web.trusted-proxies},
 * in which case a forwarding header may supply it ({@code WEB-CLIENTIP-2} to {@code WEB-CLIENTIP-4}; the
 * resolution rule is {@code WEB-CORE-PROXY-3} to {@code WEB-CORE-PROXY-5}). Naming a peer that does not
 * overwrite the forwarding header lets a client spoof its own address ({@code WEB-CLIENTIP-6}).
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.CLASS)
public @interface ClientIp {}
