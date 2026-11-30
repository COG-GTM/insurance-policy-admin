package com.acme.insurance.premiumbatch.api;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Loads the locked contract files from premium-batch/contract. */
final class ContractSupport {

    static final Path CONTRACT_DIR = Path.of("contract");
    // Keep JSON numbers as exact BigDecimals so money (2 dp) and factor (4 dp) scale is visible.
    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .nodeFactory(JsonNodeFactory.withExactBigDecimals(true))
            .build();

    private ContractSupport() {
    }

    static JsonNode example() throws IOException {
        return MAPPER.readTree(Files.readString(CONTRACT_DIR.resolve("batch-run-result.example.json")));
    }

    static List<String> exampleReportLines() throws IOException {
        List<String> lines = new ArrayList<>();
        example().get("reportLines").forEach(n -> lines.add(n.asText()));
        return lines;
    }

    static Set<ValidationMessage> validate(String json) throws IOException {
        SchemaValidatorsConfig config = SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build();
        JsonSchema schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema(Files.readString(CONTRACT_DIR.resolve("batch-run-result.schema.json")), config);
        return schema.validate(MAPPER.readTree(json));
    }

    static JsonNode parse(String json) throws IOException {
        return MAPPER.readTree(json);
    }
}
