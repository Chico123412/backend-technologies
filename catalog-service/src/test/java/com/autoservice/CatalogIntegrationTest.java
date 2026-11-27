package com.autoservice;

import com.autoservice.repository.ServiceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CatalogIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ServiceRepository repository;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper json;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean ClientRegistrationRepository clients;

    private static final String BODY = """
            {"name":"Заміна масла","description":"Моторна олива", "price":500.00,"durationMinutes":45}
            """;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        when(decoder.decode("admin-token")).thenReturn(token("admin-token", "ADMIN"));
        when(decoder.decode("user-token")).thenReturn(token("user-token", "USER"));
        when(decoder.decode("invalid-token")).thenThrow(new BadJwtException("Invalid token"));
        when(clients.findByRegistrationId("keycloak")).thenReturn(ClientRegistration.withRegistrationId("keycloak")
                .clientId("autoservice-web").clientSecret("secret")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("openid", "profile")
                .authorizationUri("http://localhost:8081/realms/autoservice/protocol/openid-connect/auth")
                .tokenUri("http://localhost:8081/realms/autoservice/protocol/openid-connect/token")
                .jwkSetUri("http://localhost:8081/realms/autoservice/protocol/openid-connect/certs")
                .userInfoUri("http://localhost:8081/realms/autoservice/protocol/openid-connect/userinfo")
                .userNameAttributeName("sub").clientName("Keycloak").build());
    }

    @Autowired org.springframework.jdbc.core.JdbcTemplate eventJdbc;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @Autowired com.autoservice.service.CatalogService catalogService;

    @Autowired org.springframework.amqp.rabbit.core.RabbitTemplate eventRabbit;

    @Test
    void internalCatalogEndpointReturnsDataAnd404() throws Exception {
        var item = new com.autoservice.entity.ServiceItem();
        item.setName("Огляд");
        item.setPrice(new BigDecimal("123.45"));
        item.setDurationMinutes(30);
        long id = repository.saveAndFlush(item).getId();

        mvc.perform(get("/internal/catalog/{id}", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value(123.45))
                .andExpect(jsonPath("$.durationMinutes").value(30));
        mvc.perform(get("/internal/catalog/999999")).andExpect(status().isNotFound());
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "RUN_RABBITMQ_TESTS", matches = "true")
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void brokerGetsOnlyCommittedEventsAndKeepsThemWithoutConsumer() throws Exception {
        var admin = new org.springframework.amqp.rabbit.core.RabbitAdmin(eventRabbit.getConnectionFactory());
        admin.declareExchange(new org.springframework.amqp.core.DirectExchange("catalog.events", true, false));
        var queue = new org.springframework.amqp.core.Queue("reporting.catalog-events", true);
        admin.declareQueue(queue);
        admin.declareBinding(org.springframework.amqp.core.BindingBuilder.bind(queue)
                .to(new org.springframework.amqp.core.DirectExchange("catalog.events")).with("service.changed"));
        admin.purgeQueue(queue.getName(), false);
        eventJdbc.update("DELETE FROM catalog_event_outbox");
        var relay = new com.autoservice.messaging.CatalogEventRelay(eventJdbc, eventRabbit);
        var request = new com.autoservice.dto.ServiceRequest("Огляд", "Перевірка", new BigDecimal("100"), 30);
        var tx = new org.springframework.transaction.support.TransactionTemplate(transactions);
        var worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            tx.execute(status -> {
                catalogService.create(request);
                try {
                    worker.submit(relay::publishPending).get(5, java.util.concurrent.TimeUnit.SECONDS);
                } catch (Exception error) {
                    throw new IllegalStateException(error);
                }
                assertThat(admin.getQueueProperties(queue.getName()).get("QUEUE_MESSAGE_COUNT")).isEqualTo(0);
                status.setRollbackOnly();
                return null;
            });
        } finally {
            worker.shutdownNow();
        }
        relay.publishPending();
        assertThat(admin.getQueueProperties(queue.getName()).get("QUEUE_MESSAGE_COUNT")).isEqualTo(0);

        catalogService.create(request);
        catalogService.create(request);
        relay.publishPending();
        assertThat(admin.getQueueProperties(queue.getName()).get("QUEUE_MESSAGE_COUNT")).isEqualTo(2);
        var first = eventRabbit.receive(queue.getName(), 2000);
        var second = eventRabbit.receive(queue.getName(), 2000);
        assertThat(first).isNotNull();
        assertThat(second).isNotNull();
        assertThat(json.readValue(first.getBody(), com.autoservice.messaging.ServiceEvent.class).action())
                .isEqualTo("CREATED");
        assertThat(json.readValue(second.getBody(), com.autoservice.messaging.ServiceEvent.class).action())
                .isEqualTo("CREATED");
        assertThat(admin.getQueueProperties(queue.getName()).get("QUEUE_MESSAGE_COUNT")).isEqualTo(0);

        // Ці дві події обробить reporting-service у наступному модулі Maven.
        catalogService.create(request);
        catalogService.create(request);
        relay.publishPending();
        assertThat(admin.getQueueProperties(queue.getName()).get("QUEUE_MESSAGE_COUNT")).isEqualTo(2);
    }

    @Test
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void committedCrudCreatesThreeEventsAndRollbackCreatesNone() {
        eventJdbc.update("DELETE FROM catalog_event_outbox");
        var tx = new org.springframework.transaction.support.TransactionTemplate(transactions);
        var request = new com.autoservice.dto.ServiceRequest("Огляд", "Перевірка", new BigDecimal("100"), 30);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.execute(status -> {
            catalogService.create(request);
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(eventJdbc.queryForObject("SELECT COUNT(*) FROM catalog_event_outbox", Integer.class)).isZero();

        var item = catalogService.create(request);
        catalogService.update(item.id(), request);
        catalogService.delete(item.id());
        assertThat(eventJdbc.queryForList("SELECT action FROM catalog_event_outbox", String.class))
                .containsExactlyInAnyOrder("CREATED", "UPDATED", "DELETED");
        assertThat(eventJdbc.queryForObject("SELECT COUNT(*) FROM catalog_event_outbox WHERE published = false",
                Integer.class)).isEqualTo(3);
    }

    @Test
    void adminSummaryCombinesActualCatalogQueries() throws Exception {
        mvc.perform(post("/api/services").header("Authorization", "Bearer admin-token")
                .contentType("application/json").content(BODY)).andExpect(status().isCreated());
        mvc.perform(post("/api/services").header("Authorization", "Bearer admin-token")
                .contentType("application/json").content(BODY.replace("500.00", "300.00").replace("45", "90")))
                .andExpect(status().isCreated());

        var result = mvc.perform(get("/api/admin/catalog/summary")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(result)).andExpect(status().isOk())
                .andExpect(jsonPath("$.maxPrice").value(500))
                .andExpect(jsonPath("$.maxDurationMinutes").value(90));
        mvc.perform(get("/api/admin/catalog/summary").header("Authorization", "Bearer user-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void crudPersistsChangesAndReturnsExpectedStatuses() throws Exception {
        String body = mvc.perform(post("/api/services").header("Authorization", "Bearer admin-token")
                        .contentType("application/json").content(BODY))
                .andExpect(status().isCreated()).andExpect(header().string("Location", containsString("/api/services/")))
                .andReturn().getResponse().getContentAsString();
        long id = json.readTree(body).get("id").asLong();
        assertThat(repository.findById(id).orElseThrow().getPrice()).isEqualByComparingTo(new BigDecimal("500"));
        mvc.perform(get("/api/services/{id}", id).header("Authorization", "Bearer user-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.durationMinutes").value(45));
        mvc.perform(put("/api/services/{id}", id).header("Authorization", "Bearer admin-token")
                        .contentType("application/json").content(BODY.replace("500.00", "650.00")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.price").value(650));
        assertThat(repository.findById(id).orElseThrow().getPrice()).isEqualByComparingTo(new BigDecimal("650"));
        mvc.perform(delete("/api/services/{id}", id).header("Authorization", "Bearer admin-token"))
                .andExpect(status().isNoContent());
        assertThat(repository.findById(id)).isEmpty();
        mvc.perform(get("/api/services/{id}", id).header("Authorization", "Bearer user-token"))
                .andExpect(status().isNotFound());
    }

    @Test
    void anonymousApiRequestReturns401() throws Exception {
        mvc.perform(get("/api/services")).andExpect(status().isUnauthorized());
    }

    @Test
    void invalidTokenReturns401() throws Exception {
        mvc.perform(get("/api/services").header("Authorization", "Bearer invalid-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void uiSessionCannotAuthenticateApi() throws Exception {
        var authentication = new UsernamePasswordAuthenticationToken("manager", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
        mvc.perform(get("/api/services").sessionAttr("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(authentication)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void filterChainBlocksUserFromAdminSummary() throws Exception {
        mvc.perform(get("/api/admin/summary").header("Authorization", "Bearer user-token"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/summary").header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.serviceCount").value(0));
    }

    @Test
    void preAuthorizeBlocksUserFromWriting() throws Exception {
        mvc.perform(post("/api/services").header("Authorization", "Bearer user-token")
                        .contentType("application/json").content(BODY)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/services/999").header("Authorization", "Bearer user-token"))
                .andExpect(status().isForbidden());
        assertThat(repository.count()).isZero();
    }

    @Test
    void invalidInputReturns400WithoutSaving() throws Exception {
        mvc.perform(post("/api/services").header("Authorization", "Bearer admin-token")
                        .contentType("application/json").content(BODY.replace("500.00", "-10")))
                .andExpect(status().isBadRequest());
        assertThat(repository.count()).isZero();
    }

    @Test
    void anonymousUiRequestRedirectsToLogin() throws Exception {
        mvc.perform(get("/services")).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("http://localhost/oauth2/authorization/keycloak"));
    }

    @Test
    void loginStartsRedirectToKeycloak() throws Exception {
        mvc.perform(get("/oauth2/authorization/keycloak"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", containsString("localhost:8081/realms/autoservice/protocol/openid-connect/auth")));
    }

    @Test
    void uiShowsCatalogForOidcUser() throws Exception {
        mvc.perform(get("/services").with(oidcLogin()))
                .andExpect(status().isOk()).andExpect(view().name("catalog"));
    }

    @Test
    void adminFormContainsCsrfAndRejectsMissingToken() throws Exception {
        mvc.perform(get("/services/new").with(oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk()).andExpect(content().string(containsString("_csrf")));
        mvc.perform(post("/services").with(oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .param("name", "Test").param("price", "50").param("durationMinutes", "30"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanCreateThroughUi() throws Exception {
        mvc.perform(post("/services").with(oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))).with(csrf())
                        .param("name", "Діагностика").param("description", "Огляд авто").param("price", "300").param("durationMinutes", "30"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/services"));
        assertThat(repository.findAll()).singleElement().extracting("name").isEqualTo("Діагностика");
    }

    @Test
    void profileUsesUsernameResolvedFromBearerToken() throws Exception {
        var jwt = Jwt.withTokenValue("profile-token").header("alg", "RS256").subject("internal-id")
                .claim("preferred_username", "client")
                .claim("realm_access", Map.of("roles", List.of("USER"))).build();
        when(decoder.decode("profile-token")).thenReturn(jwt);

        mvc.perform(get("/api/profile").header("Authorization", "Bearer profile-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value("client"));
    }

    @Test
    void profileWithoutTokenReturns401() throws Exception {
        mvc.perform(get("/api/profile")).andExpect(status().isUnauthorized());
    }

    @Test
    void longServiceWithoutDescriptionIsRejectedThroughApi() throws Exception {
        String body = """
                {"name":"Діагностика","description":" ","price":300,"durationMinutes":90}
                """;
        mvc.perform(post("/api/services").header("Authorization", "Bearer admin-token")
                        .contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
        assertThat(repository.count()).isZero();
    }

    @Test
    void longServiceWithDescriptionIsAcceptedThroughApi() throws Exception {
        mvc.perform(post("/api/services").header("Authorization", "Bearer admin-token")
                        .contentType("application/json").content(BODY.replace("45", "90")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.durationMinutes").value(90));
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    void longServiceWithoutDescriptionShowsFieldErrorInUi() throws Exception {
        mvc.perform(post("/services").with(oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                        .with(csrf()).param("name", "Діагностика").param("description", " ")
                        .param("price", "300").param("durationMinutes", "90"))
                .andExpect(status().isOk()).andExpect(view().name("service-form"))
                .andExpect(model().attributeHasFieldErrors("form", "description"))
                .andExpect(content().string(containsString("Для послуги тривалістю понад 60 хвилин потрібно вказати опис")));
        assertThat(repository.count()).isZero();
    }

    @Test
    void quoteEndpointsDemonstrateExternalAndInternalCalls() throws Exception {
        var item = new com.autoservice.entity.ServiceItem();
        item.setName("Діагностика");
        item.setDescription("Огляд авто");
        item.setPrice(new BigDecimal("100.01"));
        item.setDurationMinutes(30);
        long id = repository.saveAndFlush(item).getId();
        String body = "[" + id + "," + id + "]";
        mvc.perform(post("/api/quotes").header("Authorization", "Bearer user-token")
                        .contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(190.02));
        mvc.perform(post("/api/quotes/self-invocation").header("Authorization", "Bearer user-token")
                        .contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(190.019));
        mvc.perform(post("/api/quotes").header("Authorization", "Bearer user-token")
                        .contentType("application/json").content("[]"))
                .andExpect(status().isBadRequest());
    }

    private Jwt token(String value, String role) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject("test-user")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300))
                .claim("realm_access", Map.of("roles", List.of(role))).build();
    }

    @Test
    void idempotencyReplaysStatusLocationAndBodyWithoutSecondCreation() throws Exception {
        String key = java.util.UUID.randomUUID().toString();
        var first = mvc.perform(post("/api/services").with(jwt().jwt(j -> j.subject("admin-one"))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .header("Idempotency-Key", key).contentType("application/json").content(BODY))
                .andExpect(status().isCreated()).andReturn().getResponse();
        var second = mvc.perform(post("/api/services").with(jwt().jwt(j -> j.subject("admin-one"))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .header("Idempotency-Key", key).contentType("application/json").content(BODY))
                .andExpect(status().isCreated()).andReturn().getResponse();
        assertThat(second.getContentAsString()).isEqualTo(first.getContentAsString());
        assertThat(second.getHeader("Location")).isEqualTo(first.getHeader("Location"));
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    void sameKeyForDifferentUsersCreatesTwoObjectsAndMissingKeyWorksNormally() throws Exception {
        String key = java.util.UUID.randomUUID().toString();
        for (String user : List.of("admin-one", "admin-two")) {
            mvc.perform(post("/api/services").with(jwt().jwt(j -> j.subject(user))
                    .authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                    .header("Idempotency-Key", key).contentType("application/json").content(BODY))
                    .andExpect(status().isCreated());
        }
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/services").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                    .contentType("application/json").content(BODY)).andExpect(status().isCreated());
        }
        assertThat(repository.count()).isEqualTo(4);
    }

    @Test
    void invalidIdempotencyKeyReturns400AndUnauthorizedUserCannotReplay() throws Exception {
        mvc.perform(post("/api/services").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .header("Idempotency-Key", " ").contentType("application/json").content(BODY))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/services").header("Idempotency-Key", "any")
                .contentType("application/json").content(BODY)).andExpect(status().isUnauthorized());
        assertThat(repository.count()).isZero();
    }
}
