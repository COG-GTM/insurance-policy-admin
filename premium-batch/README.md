# premium-batch — PREMBAT on Spring Batch (PAR-39)

Java 21 / Spring Boot 3.3 / Spring Batch 5 port of `cobol/programs/PREMBAT.cbl`.
It rates every active policy, writes `ACMEINS.PREMIUMS` and produces the 132-column PREMRPT report.
REST responses follow the locked contract in [`contract/`](contract/README.md).

## Run

```bash
cd premium-batch
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 mvn spring-boot:run
# or
mvn package && java -jar target/premium-batch-1.0.0.jar
```

- Starts on port **8080** with the `local` profile (the default).
- `local` uses in-memory H2 (DB2 mode), seeded from copies of `java-facade`'s `schema.sql` and `data.sql`.
  That gives 3 active policies: HOM, AUT and CGL.
- Other profiles must supply `spring.datasource.*` (for example through environment variables).
- To fix the business date, set `premium-batch.fixed-instant=2026-11-30T01:00:00Z`. Otherwise the system clock is used.
- Exposed: the API below and `/actuator/health`. No H2 console, no other actuator endpoints.

## Endpoints

| Method and path | Result |
|---|---|
| `POST /api/v1/premium-batch/runs` | Runs the job synchronously; `200` + `BatchRunResult` |
| `GET /api/v1/premium-batch/runs/latest` | Last `BatchRunResult` (kept in memory); `404` if no run yet |
| `GET /api/v1/premium-batch/runs/latest/report` | `reportLines` joined by `\n`, `text/plain`; `404` if no run yet |

```bash
curl -s -X POST localhost:8080/api/v1/premium-batch/runs | jq '.totalFinalPremium'   # 3231.75
curl -s localhost:8080/api/v1/premium-batch/runs/latest/report
```

## How the COBOL maps

| PREMBAT | Port |
|---|---|
| `POL_CURSOR` (`POLICY_STATUS = 'AC'`, ordered by `POLICY_NUMBER`) | `JdbcCursorItemReader` in step `3000-PROCESS-POLICIES` |
| `3200-CALCULATE-PREMIUM` | `PremiumCalculator` (the item processor) |
| `3300-WRITE-PREMIUM-RECORD` | `PremiumsWriter` |
| `1000-INITIALIZE` / `4000-WRITE-SUMMARY` report lines | `PremiumReport`, emitted by step `4000-WRITE-SUMMARY` |
| `9999-TERMINATE` return code | `returnCode` 4 when `policiesError > 0`, else 0 |
| `2000-LOAD-RATING-TABLES` | Not ported: PREMBAT opens and closes `TERR_CURSOR` without using it |

**Rates.** The base rate comes from the POLICY-TYPE 88-levels: AUT 850, HOM 1200, COM 5000, LIF 400, HLT 3500, anything else 1000.
CGL is not COM, so it rates as "other". The territory, class and experience factors are all 1.00.
Tax is 0.0350 of the modified premium, plus a flat $25 surcharge.

**Decimal semantics.** `Pic` models a numeric PICTURE such as `S9(09)V99 COMP-3`.
- None of PREMBAT's `COMPUTE`s has `ROUNDED`, so every result is **truncated** to the PICTURE's scale (`RoundingMode.DOWN`).
  Example: 1.30 × 0.0350 = 0.0455 is stored as 0.04.
- `Pic.storeRounded` gives the `ROUNDED` clause semantics (`HALF_UP`). It is tested but PREMBAT does not use it.
- Values too big for the PICTURE lose their leading digits, because there is no `ON SIZE ERROR`.

**Re-runs.** Each policy deletes PREMBAT's own earlier row for the same key, then inserts.
The key is the policy number, coverage 1 and the term effective date.
- Clicking Run twice (same day or a later day) therefore still shows 3 updated, not PK clashes.
- Rows written by other programs (`CALC_BY` other than `PREMBAT`) are never deleted.
  They still clash and count as errors: `policiesError`, an `errors[]` entry, result status `ERROR`, return code 4 and `COMPLETED_WITH_WARNINGS`.
- Each policy runs in a nested transaction (a savepoint), so one failed insert does not undo the others.

**Legacy report defect.** PREMBAT `STRING`s `WS-FINAL-PREMIUM` into the report line, but that field is COMP-3.
GnuCOBOL copies the raw packed bytes (for example `x'00000126700C'`), and IBM Enterprise COBOL rejects the operand.
The port prints the intended `PIC 9(09)V99` value with an explicit point (`000001267.00`), as the contract specifies.

## Tests

`mvn verify` (JDK 21). `compat/build_modules.sh` finds this module and builds it with `JAVA_HOME_21_X64`.

- `PicTest`, `PremiumCalculatorTest`, `PremiumReportTest`: characterization of the COBOL decimal rules, rates and the report layout.
- `PremiumBatchGoldenMasterTest`: a run on 2026-11-30 must reproduce `contract/batch-run-result.example.json`.
  The report must match byte for byte, the results field by field, and the response must validate against the schema.
  It also checks the PREMIUMS rows and re-runs.
- `PremiumBatchInsertErrorTest`: forces a PK clash and checks the counters, return code 4 and the report totals.
