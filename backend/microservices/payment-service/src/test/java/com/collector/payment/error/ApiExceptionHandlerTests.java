package com.collector.payment.error;

import com.collector.payment.card.CardDeclinedException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Chaque erreur métier devient la réponse HTTP prévue, avec le même corps JSON : code, libellé, message. */
class ApiExceptionHandlerTests {

    private static final String MESSAGE = "Message destiné à l'utilisateur";

    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new FailingController())
            .setControllerAdvice(new ApiExceptionHandler())
            .build();

    @ParameterizedTest
    @CsvSource({
            "not-found, 404",
            "conflict, 409",
            "declined, 402"
    })
    void businessErrorBecomesTheExpectedHttpResponse(String kind, int expectedStatus) throws Exception {
        mockMvc.perform(get("/fail/" + kind))
                .andExpect(status().is(expectedStatus))
                .andExpect(jsonPath("$.status").value(expectedStatus))
                .andExpect(jsonPath("$.error").isNotEmpty())
                .andExpect(jsonPath("$.message").value(MESSAGE));
    }

    @RestController
    static class FailingController {

        @GetMapping("/fail/{kind}")
        String fail(@PathVariable("kind") String kind) {
            throw switch (kind) {
                case "not-found" -> new NotFoundException(MESSAGE);
                case "conflict" -> new ConflictException(MESSAGE);
                case "declined" -> new CardDeclinedException(MESSAGE);
                default -> new IllegalArgumentException(kind);
            };
        }
    }
}
