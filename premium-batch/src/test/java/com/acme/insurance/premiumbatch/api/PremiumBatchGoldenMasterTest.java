package com.acme.insurance.premiumbatch.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Golden master: running PREMBAT's port over the seeded H2 data with the business date fixed
 * to 2026-11-30 must reproduce the contract example (report byte-for-byte, results field by field).
 */
@SpringBootTest(properties = {
    "premium-batch.fixed-instant=2026-11-30T01:00:00Z",
    "spring.datasource.url=jdbc:h2:mem:golden;DB_CLOSE_DELAY=-1;MODE=DB2"
})
@AutoConfigureMockMvc
@DirtiesContext
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PremiumBatchGoldenMasterTest {

    private static final String RUNS = "/api/v1/premium-batch/runs";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private JsonNode runBatch() throws Exception {
        String body = mvc.perform(post(RUNS))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getContentAsString();
        assertThat(ContractSupport.validate(body)).as("schema violations").isEmpty();
        return ContractSupport.parse(body);
    }

    @Test
    @Order(1)
    void latestIs404BeforeAnyRun() throws Exception {
        mvc.perform(get(RUNS + "/latest")).andExpect(status().isNotFound());
        mvc.perform(get(RUNS + "/latest/report")).andExpect(status().isNotFound());
    }

    @Test
    @Order(2)
    void firstRunMatchesContractExample() throws Exception {
        JsonNode actual = runBatch();
        JsonNode expected = ContractSupport.example();

        for (String field : List.of("runDate", "status", "returnCode", "policiesRead",
                "policiesUpdated", "policiesError")) {
            assertThat(actual.get(field)).as(field).isEqualTo(expected.get(field));
        }
        assertThat(actual.get("startedAt").asText()).isEqualTo("2026-11-30T01:00:00Z");
        assertThat(actual.get("runId").asText()).isNotBlank();
        assertThat(actual.get("totalFinalPremium").decimalValue()).isEqualByComparingTo("3231.75");
        assertThat(actual.get("errors")).isEmpty();

        JsonNode results = actual.get("results");
        assertThat(results).hasSize(3);
        for (int i = 0; i < 3; i++) {
            JsonNode a = results.get(i);
            JsonNode e = expected.get("results").get(i);
            e.fieldNames().forEachRemaining(f -> {
                if (e.get(f).isNumber()) {
                    assertThat(a.get(f).decimalValue()).as(f).isEqualByComparingTo(e.get(f).decimalValue());
                } else {
                    assertThat(a.get(f)).as(f).isEqualTo(e.get(f));
                }
            });
            assertThat(a.size()).isEqualTo(e.size());
        }
        assertThat(results.findValuesAsText("finalPremium"))
                .containsExactly("1267.00", "904.75", "1060.00");
        assertThat(results.get(0).get("territoryFactor").decimalValue()).isEqualTo(new BigDecimal("1.0000"));
        assertThat(results.get(0).get("discountPct").decimalValue()).isEqualTo(new BigDecimal("0.00"));

        List<String> lines = toList(actual.get("reportLines"));
        assertThat(lines).allSatisfy(l -> assertThat(l).hasSize(132));
        assertThat(lines).containsExactlyElementsOf(ContractSupport.exampleReportLines());
    }

    @Test
    @Order(3)
    void premiumsRowsMatchParagraph3300() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM ACMEINS.PREMIUMS ORDER BY POLICY_NUMBER");
        assertThat(rows).hasSize(3);
        Map<String, Object> hom = rows.get(0);
        assertThat(hom.get("POLICY_NUMBER")).isEqualTo("POL-00000001");
        assertThat(((Number) hom.get("COVERAGE_SEQ")).intValue()).isEqualTo(1);
        assertThat(hom.get("TERM_EFFECTIVE_DATE").toString()).isEqualTo("2025-01-01");
        assertThat(hom.get("TERM_EXPIRY_DATE").toString()).isEqualTo("2026-01-01");
        assertThat(hom.get("BASE_RATE")).isEqualTo(new BigDecimal("1200.0000"));
        assertThat(hom.get("TERRITORY_FACTOR")).isEqualTo(new BigDecimal("1.0000"));
        assertThat(hom.get("CLASS_FACTOR")).isEqualTo(new BigDecimal("1.0000"));
        assertThat(hom.get("EXPERIENCE_MOD")).isEqualTo(new BigDecimal("1.0000"));
        assertThat(hom.get("SCHEDULE_MOD")).isEqualTo(new BigDecimal("1.0000"));
        assertThat(hom.get("DISCOUNT_PCT")).isEqualTo(new BigDecimal("0.00"));
        assertThat(hom.get("SURCHARGE_AMT")).isEqualTo(new BigDecimal("25.00"));
        assertThat(hom.get("TAX_AMT")).isEqualTo(new BigDecimal("42.00"));
        assertThat(hom.get("TOTAL_PREMIUM")).isEqualTo(new BigDecimal("1267.00"));
        assertThat(hom.get("INSTALLMENT_CODE")).isEqualTo("AN");
        assertThat(hom.get("CALC_DATE").toString()).isEqualTo("2026-11-30");
        assertThat(hom.get("CALC_BY").toString().trim()).isEqualTo("PREMBAT");
        assertThat(rows).extracting(r -> r.get("TOTAL_PREMIUM"))
                .containsExactly(new BigDecimal("1267.00"), new BigDecimal("904.75"), new BigDecimal("1060.00"));
    }

    @Test
    @Order(4)
    void latestAndReportServeTheLastRun() throws Exception {
        String latest = mvc.perform(get(RUNS + "/latest"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(ContractSupport.validate(latest)).isEmpty();
        assertThat(ContractSupport.parse(latest).get("policiesUpdated").asInt()).isEqualTo(3);

        String report = mvc.perform(get(RUNS + "/latest/report"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andReturn().getResponse().getContentAsString();
        assertThat(report).isEqualTo(String.join("\n", ContractSupport.exampleReportLines()));
    }

    @Test
    @Order(5)
    void rerunSameDayReplacesPrembatRowsAndStillUpdatesAll() throws Exception {
        JsonNode first = ContractSupport.parse(mvc.perform(get(RUNS + "/latest"))
                .andReturn().getResponse().getContentAsString());
        JsonNode again = runBatch();
        assertThat(again.get("runId").asText()).isNotEqualTo(first.get("runId").asText());
        assertThat(again.get("policiesUpdated").asInt()).isEqualTo(3);
        assertThat(again.get("policiesError").asInt()).isZero();
        assertThat(again.get("returnCode").asInt()).isZero();
        assertThat(toList(again.get("reportLines"))).containsExactlyElementsOf(ContractSupport.exampleReportLines());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ACMEINS.PREMIUMS", Integer.class)).isEqualTo(3);
    }

    @Test
    @Order(6)
    void rerunOnALaterDayReplacesPrembatRowsForTheSameTerm() throws Exception {
        jdbc.update("UPDATE ACMEINS.PREMIUMS SET CALC_DATE = DATE '2026-11-29'");
        JsonNode again = runBatch();
        assertThat(again.get("policiesUpdated").asInt()).isEqualTo(3);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM ACMEINS.PREMIUMS WHERE CALC_DATE = DATE '2026-11-30'", Integer.class))
                .isEqualTo(3);
    }

    private static List<String> toList(JsonNode array) {
        return java.util.stream.StreamSupport.stream(array.spliterator(), false).map(JsonNode::asText).toList();
    }
}
