package com.collector.collection.api;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Une annonce refusée puis renvoyée avec le même nom ne doit pas laisser de doublons. */
@SpringBootTest
@AutoConfigureMockMvc
class RefusedListingRetryTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void sameRefusedListingSentAgainIsNotDuplicated() throws Exception {
        UUID seller = UUID.randomUUID();

        String first = send(seller, "Carte ancienne", "Écrivez-moi à vendeur@mail.com");
        String second = send(seller, "carte ancienne", "Appelez-moi : vendeur@mail.com");
        String third = send(seller, "Carte ancienne", "Contactez vendeur@mail.com");

        assertThat((String) JsonPath.read(first, "$.status")).isEqualTo("REJECTED");
        assertThat((String) JsonPath.read(second, "$.id")).isEqualTo(JsonPath.read(first, "$.id"));
        assertThat((String) JsonPath.read(third, "$.id")).isEqualTo(JsonPath.read(first, "$.id"));
        assertThat(listingsOf(seller)).hasSize(1);
    }

    @Test
    void correctedListingBecomesTheSameListingAndIsApproved() throws Exception {
        UUID seller = UUID.randomUUID();

        String refused = send(seller, "Pièce ancienne", "Écrivez-moi à vendeur@mail.com");
        String corrected = send(seller, "Pièce ancienne", "Pièce en bon état, sans défaut");

        assertThat((String) JsonPath.read(corrected, "$.id")).isEqualTo(JsonPath.read(refused, "$.id"));
        assertThat((String) JsonPath.read(corrected, "$.status")).isEqualTo("APPROVED");
        assertThat(listingsOf(seller)).hasSize(1);
    }

    @Test
    void anotherSellerWithTheSameNameGetsOwnListing() throws Exception {
        String mine = send(UUID.randomUUID(), "Timbre rare", "Écrivez-moi à vendeur@mail.com");
        String other = send(UUID.randomUUID(), "Timbre rare", "Écrivez-moi à vendeur@mail.com");

        assertThat((String) JsonPath.read(other, "$.id")).isNotEqualTo(JsonPath.read(mine, "$.id"));
    }

    @Test
    void differentNamesStaySeparateListings() throws Exception {
        UUID seller = UUID.randomUUID();

        send(seller, "Objet un", "Écrivez-moi à vendeur@mail.com");
        send(seller, "Objet deux", "Écrivez-moi à vendeur@mail.com");

        assertThat(listingsOf(seller)).hasSize(2);
    }

    private String send(UUID seller, String name, String description) throws Exception {
        String body = """
                {
                  "name": "%s",
                  "category": "Timbres",
                  "description": "%s",
                  "price": 25.00,
                  "shippingCost": 3.00,
                  "condition": "GOOD"
                }
                """.formatted(name, description);

        return mockMvc.perform(post("/api/collectibles")
                        .with(jwt().jwt(token -> token.subject(seller.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private List<Object> listingsOf(UUID seller) throws Exception {
        String response = mockMvc.perform(get("/api/collectibles")
                        .param("ownerId", seller.toString())
                        .with(jwt().jwt(token -> token.subject(seller.toString()))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        return JsonPath.read(response, "$");
    }
}
