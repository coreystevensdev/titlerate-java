package dev.coreystevens.titlerate.controller;

import dev.coreystevens.titlerate.support.PostgresTestcontainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * anyRequest().authenticated() covers the root, so without an explicit
 * permitAll the demo page answers 401 to the visitor it exists for.
 */
@ActiveProfiles("test")
@Import(PostgresTestcontainer.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DemoPageTest {

    @LocalServerPort int port;
    RestTestClient rest;

    @BeforeEach
    void bindToTheRunningServer() {
        rest = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    private EntityExchangeResult<String> get(String path) {
        return rest.get().uri(path).exchange().returnResult(String.class);
    }

    @Test
    void rootServesThePageToAnAnonymousCaller() throws IOException {
        var res = get("/");

        assertThat(res.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(res.getResponseHeaders().getContentType()).isNotNull();
        assertThat(res.getResponseHeaders().getContentType().toString()).startsWith("text/html");
        assertThat(res.getResponseBody()).isNotNull();
        assertThat(res.getResponseBody().toLowerCase()).contains("<!doctype html");

        var image = Pattern.compile("<meta property=\"og:image\" content=\"https://titlerate\\.coreystevens\\.dev(/[^\"]+)\">")
            .matcher(res.getResponseBody());
        assertThat(image.find()).as("a shared link has no picture without an absolute og:image").isTrue();
        var preview = rest.get().uri(image.group(1)).exchange().returnResult(byte[].class);
        assertThat(preview.getStatus()).isEqualTo(HttpStatus.OK);
        var picture = ImageIO.read(new ByteArrayInputStream(preview.getResponseBody()));
        assertThat(picture.getWidth()).isEqualTo(1200);
        assertThat(picture.getHeight()).isEqualTo(630);
    }

    /**
     * The page posts to /api/calculate, so it has to name the same fields the
     * PremiumRequest record binds and the PremiumResponse returns. A rename on
     * either side would otherwise break the form with nothing failing.
     */
    @Test
    void pageNamesEveryFieldTheApiBinds() {
        String body = get("/").getResponseBody();

        assertThat(body).isNotNull();
        assertThat(body)
            .contains("state")
            .contains("policyType")
            .contains("amount")
            .contains("simultaneousIssue")
            .contains("/api/calculate");

        assertThat(body)
            .contains("basePremium")
            .contains("simultaneousDiscount")
            .contains("netPremium")
            .contains("ratePerThousandApplied")
            .contains("breakdown");
    }

    /**
     * Permitting the root must not widen anything else. /api/auth/me is the
     * canary: it is the one authenticated route with no business data behind it.
     */
    @Test
    void permittingTheRootDoesNotOpenAuthenticatedRoutes() {
        assertThat(get("/api/auth/me").getStatus())
            .isIn(HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN);
    }
}
