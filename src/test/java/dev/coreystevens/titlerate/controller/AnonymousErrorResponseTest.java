package dev.coreystevens.titlerate.controller;

import dev.coreystevens.titlerate.support.PostgresTestcontainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs against a real embedded server rather than MockMvc, and with no mock user.
 *
 * Both details matter. A @WithMockUser makes the servlet error dispatch
 * authenticated, and MockMvc resolves handler exceptions
 * in-process without dispatching to /error at all. Between them, a permitAll
 * endpoint can answer 400 in the suite and 403 to a real anonymous client, which is
 * what it was doing.
 */
@ActiveProfiles("test")
@Import(PostgresTestcontainer.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Sql(scripts = "/test-rates.sql")
class AnonymousErrorResponseTest {

    @LocalServerPort int port;
    RestTestClient rest;

    @BeforeEach
    void bindToTheRunningServer() {
        rest = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    private EntityExchangeResult<String> postCalculate(String body) {
        return rest.post().uri("/api/calculate")
            .contentType(MediaType.APPLICATION_JSON)
            .body(body)
            .exchange()
            .returnResult(String.class);
    }

    @Test
    void invalidStateReturns400ToAnAnonymousCaller() {
        var res = postCalculate("{\"state\":\"XX\",\"policyType\":\"OWNER\",\"amount\":100000,\"simultaneousIssue\":false}");
        assertThat(res.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void unconfiguredStatePolicyReturns404ToAnAnonymousCaller() {
        var res = postCalculate("{\"state\":\"NJ\",\"policyType\":\"OWNER\",\"amount\":50000,\"simultaneousIssue\":false}");
        assertThat(res.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    // Not 404, deliberately. An unknown path is rejected by the filter chain before
    // any handler runs, so there is nothing to report as missing, and answering 404
    // would tell an unauthenticated caller which paths exist. Pinned so that
    // permitting /error never accidentally starts disclosing the route table.
    @Test
    void unknownPathIsRejectedRatherThanDisclosed() {
        var res = rest.get().uri("/api/nonexistent").exchange().returnResult(String.class);
        assertThat(res.getStatus())
            .isIn(HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN);
    }

    @Test
    void aValidRequestStillWorksAnonymously() {
        var res = postCalculate("{\"state\":\"PA\",\"policyType\":\"OWNER\",\"amount\":50000,\"simultaneousIssue\":false}");
        assertThat(res.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(res.getResponseBody()).contains("basePremium");
    }

    // The three tests below assert the body, not just the status. Every message
    // already existed on PremiumRequest; Spring's default 400 body dropped all
    // of them, so a caller was told "Bad Request" and nothing else.
    @Test
    void anInvalidStateSaysWhichStatesAreCovered() {
        var res = postCalculate("{\"state\":\"XX\",\"policyType\":\"OWNER\",\"amount\":100000,\"simultaneousIssue\":false}");
        assertThat(res.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getResponseBody()).contains("state must be PA or NJ");
    }

    @Test
    void anAmountBelowTheFloorSaysWhatTheFloorIs() {
        var res = postCalculate("{\"state\":\"PA\",\"policyType\":\"OWNER\",\"amount\":0,\"simultaneousIssue\":false}");
        assertThat(res.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getResponseBody()).contains("amount must be at least $1");
    }

    @Test
    void aPolicyTypeOutsideTheEnumStillExplainsItself() {
        // Fails in Jackson before validation runs, so it reaches a different
        // handler than the two above and used to answer with a bare 400.
        var res = postCalculate("{\"state\":\"PA\",\"policyType\":\"NOT_A_TYPE\",\"amount\":100000,\"simultaneousIssue\":false}");
        assertThat(res.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getResponseBody()).contains("policyType is OWNER or LENDER");
    }
}
