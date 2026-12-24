package com.clipforge.server.plugins

import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin

/**
 * The address of the person calling, for rate limits.
 *
 * On your PC the app talks to the server directly, so the connection's own address is right.
 * Online, a reverse proxy (Caddy, Nginx, a load balancer) sits in front: every connection then
 * comes *from the proxy*, and all users would share one rate limit. The proxy passes the real
 * address in the `X-Forwarded-For` header, so with [trustProxy] on (`TRUST_PROXY=true`) we read it.
 *
 * Only the **last** entry is used: the proxy appends the address it saw, while anything earlier in
 * the list came from the caller and can be made up. Leave [trustProxy] off when nothing sits in
 * front of the server, or anyone could pick their own address and dodge the limits.
 */
fun ApplicationCall.clientAddress(trustProxy: Boolean): String {
    if (trustProxy) {
        val forwarded = request.headers.getAll("X-Forwarded-For")
            ?.flatMap { it.split(',') }
            ?.map { it.trim() }
            ?.lastOrNull { it.isNotEmpty() }
        if (forwarded != null) return forwarded
    }
    return request.origin.remoteHost
}
