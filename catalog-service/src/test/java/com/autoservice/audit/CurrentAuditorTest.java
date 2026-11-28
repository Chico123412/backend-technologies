package com.autoservice.audit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class CurrentAuditorTest {
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    @Test void emptyContextUsesExplicitSystemIdentity() { assertThat(CurrentAuditor.name()).isEqualTo("system"); }
    @Test void anonymousAndUnauthenticatedUseSystemIdentity() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key", "anonymous", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));
        assertThat(CurrentAuditor.name()).isEqualTo("system");
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.unauthenticated("name", "secret"));
        assertThat(CurrentAuditor.name()).isEqualTo("system");
    }
    @Test void authenticatedUsernameAndJwtAreReadFromContext() {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated("manager", null, List.of()));
        assertThat(CurrentAuditor.name()).isEqualTo("manager");
        var jwt = Jwt.withTokenValue("token").header("alg", "none").subject("user-id").claim("preferred_username", "client").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
        assertThat(CurrentAuditor.name()).isEqualTo("client");
    }
    @Test void jwtWithoutUsernameUsesSubject() {
        var jwt = Jwt.withTokenValue("token").header("alg", "none").subject("user-id").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
        assertThat(CurrentAuditor.name()).isEqualTo("user-id");
    }
}
