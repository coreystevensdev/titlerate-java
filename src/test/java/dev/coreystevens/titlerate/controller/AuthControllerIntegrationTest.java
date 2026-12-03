package dev.coreystevens.titlerate.controller;

import tools.jackson.databind.ObjectMapper;
import dev.coreystevens.titlerate.dto.AuthRequest;
import dev.coreystevens.titlerate.repository.AppUserRepository;
import dev.coreystevens.titlerate.security.AuthRateLimiter;
import dev.coreystevens.titlerate.support.PostgresTestcontainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@Import(PostgresTestcontainer.class)
@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired AuthRateLimiter rateLimiter;
    @Autowired AppUserRepository users;

    /** Register is capped at 5 an hour per address and MockMvc presents one
     *  address for the whole class, so without this the sixth registration in
     *  the file gets a 429 wherever it happens to land. Adding the duplicate
     *  email test pushed me_withTamperedToken over the edge, which is the
     *  shape of that bug: the test that fails is never the one you changed. */
    @BeforeEach
    void clearRateLimits() {
        rateLimiter.reset();
    }

    private String registerAndGetToken(String email) throws Exception {
        var req = new AuthRequest(email, "correct-horse-battery-staple");
        var result = mvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(req)))
            .andExpect(status().isCreated())
            .andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    @Test
    void me_withATokenForADeletedAccount_returns401() throws Exception {
        var email = "deleted-" + java.util.UUID.randomUUID() + "@example.com";
        var token = registerAndGetToken(email);

        users.findByEmail(email).ifPresent(users::delete);

        // The token is still signed and unexpired, so authentication succeeds
        // and only the row lookup can refuse. An endpoint that trusted the
        // principal without this check would operate on a ghost identity.
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void register_withAnAlreadyRegisteredEmail_returns409() throws Exception {
        var email = "duplicate-" + java.util.UUID.randomUUID() + "@example.com";
        registerAndGetToken(email);

        var again = new AuthRequest(email, "a-different-password");
        mvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(again)))
            .andExpect(status().isConflict());
    }

    @Test
    void login_withTheWrongPassword_returns401AndNoToken() throws Exception {
        var email = "wrongpass-" + java.util.UUID.randomUUID() + "@example.com";
        registerAndGetToken(email);

        // Same 401 and same message as an unknown email, so the response is not
        // an oracle for which accounts exist.
        var wrong = new AuthRequest(email, "not-the-password");
        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(wrong)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.token").doesNotExist());
    }

    @Test
    void login_withAnUnknownEmail_returns401() throws Exception {
        var unknown = new AuthRequest("nobody-" + java.util.UUID.randomUUID() + "@example.com",
            "correct-horse-battery-staple");
        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(unknown)))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void login_withTheRightPassword_returnsAToken() throws Exception {
        var email = "goodpass-" + java.util.UUID.randomUUID() + "@example.com";
        registerAndGetToken(email);

        var right = new AuthRequest(email, "correct-horse-battery-staple");
        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(right)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void me_withoutToken_returns403() throws Exception {
        // No credentials at all: Spring Security treats the request as the anonymous
        // principal, which fails hasRole("USER") as an access-denied case (403), not
        // a missing-authentication case (401). Same behavior anyRequest().authenticated()
        // already used before this endpoint existed.
        mvc.perform(get("/api/auth/me"))
            .andExpect(status().isForbidden());
    }

    @Test
    void me_withValidToken_returnsOwnProfile() throws Exception {
        String token = registerAndGetToken("me-owner@example.com");

        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value("me-owner@example.com"))
            .andExpect(jsonPath("$.role").value("USER"));
    }

    @Test
    void me_returnsCallersOwnIdentity_notAnotherUsers() throws Exception {
        registerAndGetToken("first-user@example.com");
        String secondToken = registerAndGetToken("second-user@example.com");

        // /me never takes a caller-supplied id: the second user's token can only ever
        // resolve to the second user's own record, regardless of who registered first.
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + secondToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value("second-user@example.com"));
    }

    @Test
    void me_withTamperedToken_returns403() throws Exception {
        String token = registerAndGetToken("tampered@example.com");
        String tampered = token.substring(0, token.length() - 5) + "XXXXX";

        // JwtFilter can't verify the tampered signature, so it never sets an
        // Authentication, and the request falls through as anonymous, same 403 path
        // as no token at all.
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tampered))
            .andExpect(status().isForbidden());
    }
}
