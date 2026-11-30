package com.acme.insurance.premiumbatch.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/**
 * A failed PREMIUMS insert is counted, not fatal (3300: ADD 1 TO WS-POLICIES-ERROR), and
 * 9999-TERMINATE sets RC 4. Forced here with a row for the same key written by another program.
 */
@SpringBootTest(properties = {
    "premium-batch.fixed-instant=2026-11-30T01:00:00Z",
    "spring.datasource.url=jdbc:h2:mem:inserterror;DB_CLOSE_DELAY=-1;MODE=DB2"
})
@AutoConfigureMockMvc
@DirtiesContext
class PremiumBatchInsertErrorTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void insertFailureCountsAsErrorWithReturnCode4() throws Exception {
        jdbc.update("INSERT INTO ACMEINS.PREMIUMS (POLICY_NUMBER, COVERAGE_SEQ, TERM_EFFECTIVE_DATE,"
                + " TERM_EXPIRY_DATE, TOTAL_PREMIUM, CALC_DATE, CALC_BY)"
                + " VALUES ('POL-00000002', 1, DATE '2025-03-15', DATE '2026-03-15', 890.50,"
                + " DATE '2026-11-01', 'POLNEW')");

        String body = mvc.perform(post("/api/v1/premium-batch/runs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(ContractSupport.validate(body)).isEmpty();
        JsonNode r = ContractSupport.parse(body);

        assertThat(r.get("status").asText()).isEqualTo("COMPLETED_WITH_WARNINGS");
        assertThat(r.get("returnCode").asInt()).isEqualTo(4);
        assertThat(r.get("policiesRead").asInt()).isEqualTo(3);
        assertThat(r.get("policiesUpdated").asInt()).isEqualTo(2);
        assertThat(r.get("policiesError").asInt()).isEqualTo(1);
        assertThat(r.get("totalFinalPremium").decimalValue()).isEqualByComparingTo("3231.75");

        assertThat(r.get("results").findValuesAsText("status")).containsExactly("UPDATED", "ERROR", "UPDATED");
        assertThat(r.get("errors")).hasSize(1);
        JsonNode error = r.get("errors").get(0);
        assertThat(error.get("policyNumber").asText()).isEqualTo("POL-00000002");
        assertThat(error.get("sqlState").asText()).isEqualTo("23505");
        assertThat(error.get("message").asText()).isNotBlank();

        List<String> lines = new java.util.ArrayList<>();
        r.get("reportLines").forEach(n -> lines.add(n.asText()));
        assertThat(lines).allSatisfy(l -> assertThat(l).hasSize(132));
        // The detail line is still written for the failed policy, as in PREMBAT.
        assertThat(lines.get(3)).startsWith("POL-00000002 PREMIUM: 000000904.75 ");
        assertThat(lines.subList(6, 9)).extracting(String::stripTrailing).containsExactly(
                "TOTAL POLICIES READ:    0000003",
                "TOTAL POLICIES UPDATED: 0000002",
                "TOTAL ERRORS:           0000001");

        // Rows written by other programs are never deleted by the re-run cleanup.
        assertThat(jdbc.queryForObject("SELECT CALC_BY FROM ACMEINS.PREMIUMS WHERE POLICY_NUMBER = 'POL-00000002'",
                String.class).trim()).isEqualTo("POLNEW");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ACMEINS.PREMIUMS", Integer.class)).isEqualTo(3);
    }
}
