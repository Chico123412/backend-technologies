package com.autoservice.audit;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

public final class CurrentAuditor {
    private CurrentAuditor() { }

    public static String name() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) return "system";
        if (auth.getPrincipal() instanceof Jwt jwt) {
            String username = jwt.getClaimAsString("preferred_username");
            if (username != null && !username.isBlank()) return username;
        }
        if (auth.getPrincipal() instanceof OidcUser user) {
            String username = user.getPreferredUsername();
            if (username != null && !username.isBlank()) return username;
        }
        return auth.getName();
    }
}
