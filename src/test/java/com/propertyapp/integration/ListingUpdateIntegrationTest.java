package com.propertyapp.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.propertyapp.entity.user.User;
import com.propertyapp.repository.locality.LocalityRepository;
import com.propertyapp.repository.property.PropertyRepository;
import com.propertyapp.repository.property.PropertyTypeRepository;
import com.propertyapp.repository.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.propertyapp.integration.Fixtures.authed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What the edit forms send is what the listing keeps (ADR-0019). The update used to drop twelve fields. */
class ListingUpdateIntegrationTest extends AbstractPostgisIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository userRepository;
    @Autowired PropertyRepository propertyRepository;
    @Autowired PropertyTypeRepository propertyTypeRepository;
    @Autowired LocalityRepository localityRepository;
    @Autowired JdbcTemplate jdbc;

    Fixtures f;
    String token;
    long listing;

    @BeforeEach
    void setUp() throws Exception {
        f = new Fixtures(mockMvc, objectMapper, userRepository, propertyRepository, propertyTypeRepository, jdbc);
        User agent = f.user("REALTOR");
        listing = f.listing(agent, "DRAFT");
        token = f.login(agent.getEmail());
    }

    @Test
    void everyFieldTheEditFormsSendIsSaved() throws Exception {
        long otherType = propertyTypeRepository.findAll().get(1).getId();
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("balconies", 2);
        changes.put("floorNumber", 4);
        changes.put("totalFloors", 9);
        changes.put("facingDirection", "SOUTH");
        changes.put("ageOfProperty", 7);
        changes.put("parkingCovered", 1);
        changes.put("parkingOpen", 3);
        changes.put("addressLine2", "Unit 5");
        changes.put("city", "Dallas");
        changes.put("state", "Texas");
        changes.put("locality", "Uptown");
        changes.put("propertyTypeId", otherType);

        update(changes).andExpect(status().isOk());

        JsonNode saved = read();
        changes.forEach((field, value) ->
                assertThat(saved.path(field).asText()).as(field).isEqualTo(String.valueOf(value)));
    }

    @Test
    void fieldsLeftOutStayAsTheyWere() throws Exception {
        update(Map.of("floorNumber", 4, "addressLine2", "Unit 5", "locality", "Uptown")).andExpect(status().isOk());
        JsonNode before = read();

        update(Map.of("title", "New title")).andExpect(status().isOk());

        JsonNode after = read();
        for (String field : new String[] {"floorNumber", "addressLine2", "locality", "city", "state", "propertyTypeId"}) {
            assertThat(after.path(field)).as(field).isEqualTo(before.path(field));
        }
    }

    @Test
    void aNewCityLeavesTheOldNeighbourhoodAndItsMapPointBehind() throws Exception {
        var locality = localityRepository.findAll().get(0);
        update(Map.of("localityId", locality.getId())).andExpect(status().isOk());
        JsonNode there = read();
        assertThat(there.path("locality").asText()).isEqualTo(locality.getName());

        // An edit form sends the old neighbourhood back unchanged next to the new city.
        update(Map.of("city", "Elsewhere", "state", "Texas", "locality", locality.getName()))
                .andExpect(status().isOk());

        var row = jdbc.queryForMap(
                "SELECT city, locality, locality_id, latitude, longitude, location FROM properties WHERE id = ?", listing);
        assertThat(row).containsEntry("city", "Elsewhere");
        for (String stale : new String[] {"locality", "locality_id", "latitude", "longitude", "location"}) {
            assertThat(row.get(stale)).as(stale).isNull();
        }
    }

    @Test
    void sendingTheSameCityBackKeepsTheNeighbourhood() throws Exception {
        var locality = localityRepository.findAll().get(0);
        update(Map.of("localityId", locality.getId())).andExpect(status().isOk());
        JsonNode there = read();

        update(Map.of("city", there.path("city").asText(), "state", there.path("state").asText(),
                "locality", locality.getName())).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT locality_id FROM properties WHERE id = ?", Long.class, listing))
                .isEqualTo(locality.getId());
    }

    @Test
    void invalidValuesAreRejectedAndNothingChanges() throws Exception {
        update(Map.of("facingDirection", "UP")).andExpect(status().isBadRequest());
        update(Map.of("ageOfProperty", -1)).andExpect(status().isBadRequest());
        update(Map.of("propertyTypeId", Long.MAX_VALUE, "title", "Should not stick")).andExpect(status().isNotFound());
        assertThat(read().path("title").asText()).isNotEqualTo("Should not stick");
    }

    @Test
    void anotherAgentCannotUseTheNewFields() throws Exception {
        String other = f.login(f.user("REALTOR").getEmail());
        mockMvc.perform(authed(put("/api/properties/{id}", listing), other)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"floorNumber\": 8}"))
                .andExpect(status().isUnauthorized());
        assertThat(read().path("floorNumber").isNull() || read().path("floorNumber").isMissingNode()).isTrue();
    }

    private ResultActions update(Map<String, ?> body) throws Exception {
        return mockMvc.perform(authed(put("/api/properties/{id}", listing), token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private JsonNode read() throws Exception {
        String body = mockMvc.perform(authed(get("/api/properties/{id}", listing), token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).path("data");
    }
}
