package dev.coreystevens.titlerate.controller;

import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The handler called directly, because one of its branches cannot be reached
 * through HTTP as the DTOs stand.
 *
 * Every constraint on PremiumRequest and AuthRequest carries a message, either
 * its own or Hibernate Validator's default, so the joined string is never
 * blank in practice. The fallback exists for a constraint added later with
 * message = "", where the alternative is a 400 whose body says nothing.
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private static MethodArgumentNotValidException withFieldErrors(FieldError... errors) throws Exception {
        var binding = new BeanPropertyBindingResult(new Object(), "premiumRequest");
        for (FieldError e : errors) binding.addError(e);
        // Any method will do; the handler only reads the binding result.
        var parameter = new MethodParameter(
            GlobalExceptionHandlerTest.class.getDeclaredMethod("placeholder", String.class), 0);
        return new MethodArgumentNotValidException(parameter, binding);
    }

    @SuppressWarnings("unused")
    private void placeholder(String ignored) {
    }

    /** The detail lives under "message"; "error" is the reason phrase. */
    private static String messageOf(org.springframework.http.ResponseEntity<Map<String, Object>> res) {
        return String.valueOf(res.getBody().get("message"));
    }

    @Test
    void messagesAreJoinedAndSorted() throws Exception {
        var ex = withFieldErrors(
            new FieldError("premiumRequest", "state", "state must be PA or NJ"),
            new FieldError("premiumRequest", "amount", "amount must be at least $1"));

        var res = handler.handleInvalid(ex);

        // Sorted, so a request failing two constraints returns them in a
        // stable order rather than whatever order the validator ran in.
        assertThat(messageOf(res)).isEqualTo("amount must be at least $1 state must be PA or NJ");
    }

    @Test
    void aFieldErrorWithNoMessageFallsBackToSomethingSayable() throws Exception {
        var ex = withFieldErrors(new FieldError("premiumRequest", "state", null));

        var res = handler.handleInvalid(ex);

        // The null is filtered out, which leaves an empty join. Returning that
        // is a 400 whose body carries no reason at all.
        assertThat(res.getStatusCode().value()).isEqualTo(400);
        assertThat(messageOf(res)).isEqualTo("The request was not valid.");
    }

    @Test
    void anUnreadableBodyNamesTheThreeFieldsAndTheirShapes() {
        var res = handler.handleUnreadable();

        // Jackson rejects a bad enum or a non-numeric amount before validation
        // runs, so this message is the only guidance that caller ever sees.
        assertThat(res.getStatusCode().value()).isEqualTo(400);
        assertThat(messageOf(res)).contains("PA or NJ").contains("OWNER or LENDER").contains("number");
    }
}
