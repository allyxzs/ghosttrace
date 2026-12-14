package com.allyxzs.ghosttrace;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Ponta a ponta real da API sobre H2 (schema criado pelo Hibernate a partir
 * das entidades; Flyway desligado neste teste): ingestão idempotente,
 * detecção de incidente, timeline, relatório, replay, stats e busca.
 * Kafka aponta para um broker inexistente de propósito — a ingestão precisa
 * sobreviver a isso (cópia durável é a fonte de verdade) e o listener fica
 * desligado.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:ghosttrace;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "spring.kafka.listener.auto-startup=false",
        "ghosttrace.kafka.bootstrap-servers=localhost:19092",
        "otel.sdk.disabled=true"
})
@AutoConfigureMockMvc
class GhostTraceIntegrationTest {

    @Autowired
    private MockMvc mvc;

    private String event(String traceId, String occurredAt) {
        return """
                {"traceId":"%s","serviceName":"checkout-api","environment":"test",
                 "eventType":"EXCEPTION","severity":"ERROR","operation":"POST /checkout",
                 "message":"Timeout | ao reservar estoque","exceptionType":"java.util.concurrent.TimeoutException",
                 "httpStatus":500,"durationMs":5000,
                 "attributes":{"orderId":"ord-1","password":"segredo"},
                 "occurredAt":"%s"}
                """.formatted(traceId, occurredAt);
    }

    @Test
    void fullInvestigationFlow() throws Exception {
        String t1 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        String t2 = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
        String now = java.time.Instant.now().minusSeconds(120).toString();
        String later = java.time.Instant.now().minusSeconds(60).toString();

        mvc.perform(post("/api/v1/events").contentType(MediaType.APPLICATION_JSON)
                        .content(event(t1, now)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.incidentDetected").value(false))
                .andExpect(jsonPath("$.duplicate").value(false));

        // Reenvio idêntico: idempotente, não duplica nem infla ocorrência.
        mvc.perform(post("/api/v1/events").contentType(MediaType.APPLICATION_JSON)
                        .content(event(t1, now)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.duplicate").value(true));

        // Segunda ocorrência do mesmo fingerprint abre o incidente.
        MvcResult second = mvc.perform(post("/api/v1/events").contentType(MediaType.APPLICATION_JSON)
                        .content(event(t2, later)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.incidentDetected").value(true))
                .andReturn();
        String body = second.getResponse().getContentAsString();
        String incidentId = body.replaceAll(".*\"incidentId\":\"([^\"]+)\".*", "$1");
        assertThat(incidentId).isNotBlank().doesNotContain("incidentDetected");

        mvc.perform(get("/api/v1/incidents").param("status", "OPEN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].occurrenceCount").value(2))
                .andExpect(jsonPath("$[0].serviceName").value("checkout-api"));

        mvc.perform(get("/api/v1/incidents/{id}/timeline", incidentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceCount").value(2))
                .andExpect(jsonPath("$.stepCount").value(2))
                .andExpect(jsonPath("$.truncated").value(false));

        MvcResult report = mvc.perform(get("/api/v1/incidents/{id}/report", incidentId))
                .andExpect(status().isOk())
                .andReturn();
        String md = report.getResponse().getContentAsString();
        assertThat(md).contains("Relatório técnico").contains("Timeout \\| ao reservar");

        mvc.perform(post("/api/v1/incidents/{id}/replay", incidentId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REGISTERED"))
                .andExpect(jsonPath("$.scenario.steps[0].attributes.orderId").value("ord-1"))
                .andExpect(jsonPath("$.scenario.steps[0].attributes.password").value("***"));

        mvc.perform(get("/api/v1/incidents/{id}/replays", incidentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("REGISTERED"));

        mvc.perform(patch("/api/v1/incidents/{id}/status", incidentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolvedAt").isNotEmpty());

        mvc.perform(get("/api/v1/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEvents").value(2))
                .andExpect(jsonPath("$.errorsLast24h").value(2));

        mvc.perform(get("/api/v1/events").param("service", "checkout").param("severity", "error"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        // Erros em JSON, sem stacktrace.
        mvc.perform(post("/api/v1/events").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceName\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
        mvc.perform(patch("/api/v1/incidents/{id}/status", incidentId)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/nao-existe"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").exists());
    }
}
