package com.propertyapp.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.propertyapp.entity.user.User;
import com.propertyapp.repository.property.PropertyRepository;
import com.propertyapp.repository.property.PropertyTypeRepository;
import com.propertyapp.repository.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.propertyapp.integration.Fixtures.authed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Closing a listing (ADR-0005 Amendment 5), and saved homes for every kind of account (ADR-0003
 * Amendment 2: former sellers and agents got 403, which the website showed as a crash or a sign-in).
 */
class ListingLifecycleIntegrationTest extends AbstractPostgisIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository userRepository;
    @Autowired PropertyRepository propertyRepository;
    @Autowired PropertyTypeRepository propertyTypeRepository;
    @Autowired JdbcTemplate jdbc;

    Fixtures f;
    User agent;
    String agentToken;

    @BeforeEach
    void setUp() throws Exception {
        f = new Fixtures(mockMvc, objectMapper, userRepository, propertyRepository, propertyTypeRepository, jdbc);
        agent = f.user("REALTOR");
        agentToken = f.login(agent.getEmail());
    }

    @Test
    void agentMarksASaleSold_pageStaysUpButTakesNoEnquiries() throws Exception {
        long id = f.listing(agent, "ACTIVE");

        setStatus(id, "SOLD", agentToken).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SOLD"));

        mockMvc.perform(get("/api/public/properties/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SOLD"))
                .andExpect(jsonPath("$.data.contactable").value(false));
        mockMvc.perform(get("/api/public/properties").param("city", f.city))
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void agentMarksARentalRented() throws Exception {
        long id = f.listing(agent, "ACTIVE");
        jdbc.update("UPDATE properties SET listing_type = 'RENT' WHERE id = ?", id);

        setStatus(id, "SOLD", agentToken).andExpect(status().isBadRequest());
        setStatus(id, "RENTED", agentToken).andExpect(status().isOk());
        assertThat(statusOf(id)).isEqualTo("RENTED");
    }

    @Test
    void aSaleCannotBeMarkedRented() throws Exception {
        long id = f.listing(agent, "ACTIVE");
        setStatus(id, "RENTED", agentToken).andExpect(status().isBadRequest());
        assertThat(statusOf(id)).isEqualTo("ACTIVE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "SOLD"})
    void agentTakesAListingOffTheMarket_thePublicPageIsGone(String from) throws Exception {
        long id = f.listing(agent, from);

        setStatus(id, "INACTIVE", agentToken).andExpect(status().isOk());

        mockMvc.perform(get("/api/public/properties/{id}", id)).andExpect(status().isGone());
    }

    @Test
    void listingAgainGoesBackThroughReview() throws Exception {
        long id = f.listing(agent, "ACTIVE");
        setStatus(id, "SOLD", agentToken).andExpect(status().isOk());

        mockMvc.perform(authed(patch("/api/properties/{id}/publish", id), agentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "PENDING_APPROVAL", "INACTIVE", "DELETION_REQUESTED"})
    void onlyALiveListingCanBeSold(String from) throws Exception {
        long id = f.listing(agent, from);
        setStatus(id, "SOLD", agentToken).andExpect(status().isBadRequest());
        assertThat(statusOf(id)).isEqualTo(from);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "PENDING_APPROVAL", "DRAFT"})
    void agentCannotSkipReview(String target) throws Exception {
        long id = f.listing(agent, "INACTIVE");
        setStatus(id, target, agentToken).andExpect(status().isForbidden());
        assertThat(statusOf(id)).isEqualTo("INACTIVE");
    }

    @Test
    void nobodyElseCanCloseAnAgentsListing() throws Exception {
        long id = f.listing(agent, "ACTIVE");
        String otherAgent = f.login(f.user("REALTOR").getEmail());
        String buyer = f.login(f.user("BUYER").getEmail());

        setStatus(id, "SOLD", otherAgent).andExpect(status().isForbidden());
        setStatus(id, "SOLD", buyer).andExpect(status().isForbidden());
        setStatus(id, "SOLD", null).andExpect(status().isUnauthorized());
        assertThat(statusOf(id)).isEqualTo("ACTIVE");
    }

    @Test
    void aSuspendedAgentCannotCloseListings() throws Exception {
        long id = f.listing(agent, "ACTIVE");
        f.suspend(agent);
        setStatus(id, "SOLD", agentToken).andExpect(status().isForbidden());
        assertThat(statusOf(id)).isEqualTo("ACTIVE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"BUYER", "SELLER", "REALTOR", "SUPER_ADMIN"})
    void everySignedInAccountCanSaveAHome(String role) throws Exception {
        long id = f.listing(agent, "ACTIVE");
        String token = f.login(f.user(role).getEmail());

        mockMvc.perform(authed(post("/api/favorites/{id}", id), token)).andExpect(status().isOk());
        mockMvc.perform(authed(get("/api/favorites/{id}/check", id), token)).andExpect(jsonPath("$.data").value(true));
        mockMvc.perform(authed(get("/api/favorites"), token)).andExpect(jsonPath("$.data.totalElements").value(1));
        mockMvc.perform(authed(get("/api/favorites/ids"), token)).andExpect(jsonPath("$.data[0]").value(id));
        mockMvc.perform(authed(delete("/api/favorites/{id}", id), token)).andExpect(status().isOk());
    }

    @Test
    void aSoldHomeStaysInSavedHomesMarkedSold() throws Exception {
        long id = f.listing(agent, "ACTIVE");
        String buyer = f.login(f.user("BUYER").getEmail());
        mockMvc.perform(authed(post("/api/favorites/{id}", id), buyer)).andExpect(status().isOk());

        setStatus(id, "SOLD", agentToken).andExpect(status().isOk());

        mockMvc.perform(authed(get("/api/favorites"), buyer))
                .andExpect(jsonPath("$.data.content[0].status").value("SOLD"));
    }

    @Test
    void aFormerSellerCanSeeTheAgentsContactDetails() throws Exception {
        long id = f.listing(agent, "ACTIVE");
        String seller = f.login(f.user("SELLER").getEmail());

        mockMvc.perform(authed(post("/api/properties/{id}/reveal-contact", id), seller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(agent.getEmail()));
    }

    private ResultActions setStatus(long id, String status, String token) throws Exception {
        return mockMvc.perform(authed(patch("/api/properties/{id}/status", id).param("status", status), token));
    }

    private String statusOf(long id) {
        return jdbc.queryForObject("SELECT status FROM properties WHERE id = ?", String.class, id);
    }
}
