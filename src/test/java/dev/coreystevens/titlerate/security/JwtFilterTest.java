package dev.coreystevens.titlerate.security;

import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The filter decides who the request is, so every arc that leaves the context
 * unauthenticated matters as much as the one that fills it. A zero-role token
 * already got through here once, which is why the role is checked separately
 * from the email rather than assumed to travel with it.
 */
class JwtFilterTest {

    private static final String SECRET = "test-secret-at-least-32-bytes-long-ok";

    private final JwtUtil jwtUtil = new JwtUtil(SECRET, "titlerate-api", 24);
    private final JwtFilter filter = new JwtFilter(jwtUtil);

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletResponse run(String headerValue) throws Exception {
        var request = new MockHttpServletRequest();
        if (headerValue != null) request.addHeader("Authorization", headerValue);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    private static String authentication() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? null : auth.getName();
    }

    @Test
    void aValidBearerTokenAuthenticatesWithItsRolePrefixed() throws Exception {
        run("Bearer " + jwtUtil.generateToken("marcus@example.com", "USER"));

        assertThat(authentication()).isEqualTo("marcus@example.com");
        // ROLE_ prefix, because hasRole("USER") looks for ROLE_USER. Without it
        // every authorised endpoint refuses a caller who did authenticate.
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
            .extracting(Object::toString)
            .containsExactly("ROLE_USER");
    }

    @Test
    void noHeaderLeavesTheRequestAnonymous() throws Exception {
        run(null);

        assertThat(authentication()).isNull();
    }

    @Test
    void aHeaderThatIsNotBearerIsIgnored() throws Exception {
        run("Basic bWFyY3VzOmh1bnRlcjI=");

        // Not an error: the filter chain continues and the endpoint's own rules
        // decide. Treating it as a token would try to parse base64 credentials.
        assertThat(authentication()).isNull();
    }

    @Test
    void aTokenWithNoRoleClaimDoesNotAuthenticate() throws Exception {
        // The exact shape of the bug this check exists for: a signed, unexpired
        // token carrying no role. It used to authenticate with an empty
        // authority list, which made every hasRole check unenforceable.
        String roleless = Jwts.builder()
            .subject("marcus@example.com")
            .issuer("titlerate-api")
            .issuedAt(Date.from(Instant.now()))
            .expiration(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
            .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(
                SECRET.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
            .compact();

        run("Bearer " + roleless);

        assertThat(authentication()).isNull();
    }

    @Test
    void anUnparseableTokenDoesNotAuthenticate() throws Exception {
        run("Bearer not.a.jwt");

        assertThat(authentication()).isNull();
    }

    @Test
    void anAlreadyAuthenticatedRequestIsNotOverwritten() throws Exception {
        var existing = new UsernamePasswordAuthenticationToken(
            "already@example.com", null, List.of());
        SecurityContextHolder.getContext().setAuthentication(existing);

        run("Bearer " + jwtUtil.generateToken("attacker@example.com", "USER"));

        // Whatever authenticated first wins. Letting a later header replace an
        // established principal is how a filter ordering change turns into an
        // identity swap.
        assertThat(authentication()).isEqualTo("already@example.com");
    }
}
