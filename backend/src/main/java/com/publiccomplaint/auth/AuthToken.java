package com.publiccomplaint.auth;

/** Shared parsing for Bearer authorization headers used by the REST controllers. */
public final class AuthToken {
    private AuthToken() { }

    public static String fromAuthorizationHeader(String header) {
        return header != null && header.startsWith("Bearer ")
                ? header.substring(7)
                : null;
    }
}
