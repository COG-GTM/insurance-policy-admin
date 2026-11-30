package com.acme.insurance.premiumbatch;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/** Golden-master parity with PREMBAT for the seed data and the locked contract examples. */
@SpringBootTest
@ActiveProfiles("local")
@Import(FixedClockConfig.class)
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:prembat-${random.uuid};DB_CLOSE_DELAY=-1;MODE=DB2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class PremiumBatchCharacterizationTest {

    private static final Path EXAMPLE_JSON = Path.of("contract/latest-run.example.json");
    private static final Path EXAMPLE_TXT = Path.of("contract/latest-run.example.txt");

    @Autowired
    PremiumBatchService service;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper mapper;

    @Test
    void seedPoliciesMatchLegacyPremiums() {
        PremiumBatchRun run = service.run();

        assertThat(run.results()).extracting(PolicyPremiumResult::policyNumber)
                .containsExactly("POL-00000001", "POL-00000002", "POL-00000003");
        assertThat(run.results()).extracting(PolicyPremiumResult::policyType)
                .containsExactly("HOM", "AUT", "CGL");
        assertThat(run.results()).extracting(PolicyPremiumResult::finalPremium)
                .containsExactly(new BigDecimal("1267.00"), new BigDecimal("904.75"), new BigDecimal("1060.00"));
        assertThat(run.results().get(2).basePremium()).isEqualTo(new BigDecimal("1000.00"));
        assertThat(run.totalFinalPremium()).isEqualTo(new BigDecimal("3231.75"));
        assertThat(run.runDate()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(run.returnCode()).isZero();
        assertThat(run.status()).isEqualTo("COMPLETED");
        assertThat(run.policiesRead()).isEqualTo(3);
        assertThat(run.policiesUpdated()).isEqualTo(3);
        assertThat(run.policiesError()).isZero();
    }

    @Test
    void runJsonEqualsContractExample() throws Exception {
        String json = mapper.writeValueAsString(service.run());

        JSONAssert.assertEquals(Files.readString(EXAMPLE_JSON), json, JSONCompareMode.STRICT);
        assertThat(json).contains("\"basePremium\":1200.00", "\"territoryFactor\":1.0000",
                "\"totalFinalPremium\":3231.75").doesNotContain("\"report\"");
    }

    @Test
    void reportEqualsContractExampleAndEveryLineIs132Chars() throws Exception {
        String report = service.run().report();

        assertThat(report).isEqualTo(Files.readString(EXAMPLE_TXT, StandardCharsets.UTF_8));
        assertThat(report).endsWith("\n");
        assertThat(report.lines()).hasSize(9).allSatisfy(line -> assertThat(line).hasSize(132));
    }

    @Test
    void premiumsRowsAreWrittenLikePrembat3300() {
        service.run();

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT * FROM ACMEINS.PREMIUMS WHERE POLICY_NUMBER = 'POL-00000002'");
        assertThat(((Number) row.get("COVERAGE_SEQ")).intValue()).isEqualTo(1);
        assertThat(row.get("TERM_EFFECTIVE_DATE").toString()).isEqualTo("2025-03-15");
        assertThat(row.get("TERM_EXPIRY_DATE").toString()).isEqualTo("2026-03-15");
        assertThat(row.get("BASE_RATE")).isEqualTo(new BigDecimal("850.0000"));
        assertThat(row.get("TERRITORY_FACTOR")).isEqualTo(new BigDecimal("1.0000"));
        assertThat(row.get("CLASS_FACTOR")).isEqualTo(new BigDecimal("1.0000"));
        assertThat(row.get("EXPERIENCE_MOD")).isEqualTo(new BigDecimal("1.0000"));
        assertThat(row.get("SCHEDULE_MOD")).isEqualTo(new BigDecimal("1.0000"));
        assertThat(row.get("DISCOUNT_PCT")).isEqualTo(new BigDecimal("0.00"));
        assertThat(row.get("SURCHARGE_AMT")).isEqualTo(new BigDecimal("25.00"));
        assertThat(row.get("TAX_AMT")).isEqualTo(new BigDecimal("29.75"));
        assertThat(row.get("TOTAL_PREMIUM")).isEqualTo(new BigDecimal("904.75"));
        assertThat(row.get("INSTALLMENT_CODE")).isEqualTo("AN");
        assertThat(row.get("CALC_DATE").toString()).isEqualTo("2026-11-30");
        assertThat(row.get("CALC_BY").toString().strip()).isEqualTo("PREMBAT");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ACMEINS.PREMIUMS", Integer.class)).isEqualTo(3);
    }

    @Test
    void sameDayRerunFailsInsertsWithReturnCode4() {
        service.run();
        PremiumBatchRun rerun = service.run();

        assertThat(rerun.policiesRead()).isEqualTo(3);
        assertThat(rerun.policiesUpdated()).isZero();
        assertThat(rerun.policiesError()).isEqualTo(3);
        assertThat(rerun.returnCode()).isEqualTo(4);
        assertThat(rerun.status()).isEqualTo("COMPLETED_WITH_WARNINGS");
        assertThat(rerun.results()).hasSize(3);
        assertThat(rerun.totalFinalPremium()).isEqualTo(new BigDecimal("3231.75"));
        assertThat(rerun.report()).contains("TOTAL POLICIES UPDATED: 0000000", "TOTAL ERRORS:           0000003");
        assertThat(rerun.report().lines()).allSatisfy(line -> assertThat(line).hasSize(132));
    }

    @Test
    void onlyActivePoliciesAreProcessed() {
        jdbc.update("UPDATE ACMEINS.POLICIES SET POLICY_STATUS = 'CN' WHERE POLICY_NUMBER = 'POL-00000002'");

        PremiumBatchRun run = service.run();

        assertThat(run.results()).extracting(PolicyPremiumResult::policyNumber)
                .containsExactly("POL-00000001", "POL-00000003");
        assertThat(run.totalFinalPremium()).isEqualTo(new BigDecimal("2327.00"));
    }
}
