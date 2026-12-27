package com.tomato.common.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.util.Arrays;

/** Finds the address of the caller. */
public final class ClientAddress {
    private ClientAddress() {}

    public static String resolve(HttpServletRequest request, String trustedProxies) {
        String peer = request.getRemoteAddr(), forwarded = request.getHeader("X-Real-IP");
        if (forwarded == null || !forwarded.matches("[0-9a-fA-F:.]{2,45}")) return peer;
        try {
            InetAddress remote = InetAddress.getByName(peer);
            for (String proxy : trustedProxies.split(",")) {
                if (proxy.isBlank()) continue;
                try {
                    if (Arrays.asList(InetAddress.getAllByName(proxy.trim())).contains(remote))
                        return InetAddress.getByName(forwarded).getHostAddress();
                } catch (java.net.UnknownHostException ignored) {
                }
            }
        } catch (java.net.UnknownHostException ignored) {
        }
        return peer;
    }
}
