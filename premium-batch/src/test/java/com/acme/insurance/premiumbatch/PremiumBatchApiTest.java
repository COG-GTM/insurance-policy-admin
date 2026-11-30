package com.acme.insurance.premiumbatch;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Import(FixedClockConfig.class)
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:prembat-${random.uuid};DB_CLOSE_DELAY=-1;MODE=DB2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class PremiumBatchApiTest {

    private static final String RUNS = "/api/v1/premium-batch/runs";

    @Autowired
    MockMvc mvc;

    @Test
    void latestAndReportAre404BeforeFirstRun() throws Exception {
        mvc.perform(get(RUNS + "/latest")).andExpect(status().isNotFound());
        mvc.perform(get(RUNS + "/latest/report")).andExpect(status().isNotFound());
    }

    @Test
    void postRunsReturnsContractPayload() throws Exception {
        mvc.perform(post(RUNS))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json(Files.readString(Path.of("contract/latest-run.example.json")), true));
    }

    @Test
    void getLatestReturnsLastRun() throws Exception {
        mvc.perform(post(RUNS)).andExpect(status().isOk());

        mvc.perform(get(RUNS + "/latest"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runId").value("PREMBAT-20261130-190000"))
                .andExpect(jsonPath("$.runDate").value("2026-11-30"))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.returnCode").value(0))
                .andExpect(jsonPath("$.totalFinalPremium").value(3231.75))
                .andExpect(jsonPath("$.results.length()").value(3))
                .andExpect(jsonPath("$.report").doesNotExist());
    }

    @Test
    void getReportReturnsPlainTextPremrpt() throws Exception {
        mvc.perform(post(RUNS)).andExpect(status().isOk());

        mvc.perform(get(RUNS + "/latest/report"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", startsWith("text/plain")))
                .andExpect(content().string(Files.readString(Path.of("contract/latest-run.example.txt"))));
    }

    @Test
    void sameDayRerunReportsWarnings() throws Exception {
        mvc.perform(post(RUNS)).andExpect(status().isOk());

        mvc.perform(post(RUNS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED_WITH_WARNINGS"))
                .andExpect(jsonPath("$.returnCode").value(4))
                .andExpect(jsonPath("$.policiesUpdated").value(0))
                .andExpect(jsonPath("$.policiesError").value(3));

        mvc.perform(get(RUNS + "/latest"))
                .andExpect(jsonPath("$.returnCode").value(4));
    }
}
