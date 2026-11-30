# PAR-39 — Premium batch shared contract (locked)

Source of truth: Jira PAR-39. This file locks the details both workstreams build against.
Subagent A (batch engine) and Subagent B (dashboard) must not change it; raise conflicts with the parent.

## Module layout

```
premium-batch/
  pom.xml                                   Spring Boot 3.x, <java.version>21</java.version>
  CONTRACT.md                               this file
  contract/latest-run.example.json          example run (exact expected values for the seed data)
  contract/latest-run.example.txt           example PREMRPT report (every line exactly 132 chars)
  src/main/java/com/acme/insurance/premiumbatch/...   (A)
  src/main/resources/application.properties           (A) server.port=8080
  src/main/resources/application-local.properties     (A) H2 in-memory, MODE=DB2
  src/main/resources/schema.sql, data.sql             (A) copies of java-facade/src/main/resources/*
  src/main/resources/static/index.html, app.js, styles.css   (B)
  src/main/resources/static/mock/latest-run.json      (B, temporary; parent deletes on integration)
  src/test/java/...                                   (A) characterization + API tests
```

`java-facade/`, `cobol/`, `jcl/`, `sql/`, `compat/` and `Makefile` stay untouched.

Run locally: `cd premium-batch && mvn package && java -jar target/premium-batch-*.jar --spring.profiles.active=local`
then open http://localhost:8080/ (the dashboard is served from `static/` at `/`).

## Endpoints

| Method | Path | Success | Other |
|---|---|---|---|
| POST | `/api/v1/premium-batch/runs` | `200`, body = run JSON | — |
| GET | `/api/v1/premium-batch/runs/latest` | `200`, body = run JSON | `404` (empty body allowed) when no run has happened since startup |
| GET | `/api/v1/premium-batch/runs/latest/report` | `200`, `Content-Type: text/plain`, PREMRPT text | `404` when no run yet |

The latest run is held in memory; a fresh start always returns 404 until the first POST.
The POST processes every `ACMEINS.POLICIES` row with `POLICY_STATUS = 'AC'`, `ORDER BY POLICY_NUMBER`.

## Run JSON

```json
{
  "runId": "string (opaque; e.g. PREMBAT-20261130-190000)",
  "runDate": "YYYY-MM-DD",
  "status": "COMPLETED | COMPLETED_WITH_WARNINGS",
  "returnCode": 0,
  "policiesRead": 3,
  "policiesUpdated": 3,
  "policiesError": 0,
  "totalFinalPremium": 3231.75,
  "results": [
    {"policyNumber": "POL-00000001", "policyType": "HOM", "basePremium": 1200.00, "territoryFactor": 1.0000, "classFactor": 1.0000, "experienceMod": 1.0000, "taxAmount": 42.00, "surcharge": 25.00, "finalPremium": 1267.00}
  ]
}
```

- Money fields are JSON numbers with scale 2; factors are JSON numbers with scale 4 (BigDecimal, plain notation).
- `status` is `COMPLETED` when `returnCode` is 0, `COMPLETED_WITH_WARNINGS` when it is 4.
- `results` has one entry per policy read, in policy-number order, including policies whose PREMIUMS insert failed.
- `totalFinalPremium` = sum of `finalPremium` over `results`.
- Full expected payload for the seed data: `contract/latest-run.example.json` (only `runId`/`runDate` vary).

## Business rules (port of PREMBAT `3200-CALCULATE-PREMIUM`)

| Policy type (88-level) | Base premium |
|---|---|
| AUT | 850.00 |
| HOM | 1200.00 |
| COM | 5000.00 |
| LIF | 400.00 |
| HLT | 3500.00 |
| anything else (incl. CGL) | 1000.00 |

- territory, class and experience factors = 1.00 (each `COMPUTE x = y * 1.00`).
- tax = mod premium × 0.0350, surcharge = flat 25.00, final = mod + tax + surcharge.
- Every `COMPUTE` result is truncated to the target picture's 2 decimals (`setScale(2, RoundingMode.DOWN)`), never rounded.
- Expected for the seed data: HOM 1267.00, AUT 904.75, CGL 1060.00, total 3231.75.

## PREMIUMS write (`3300-WRITE-PREMIUM-RECORD`)

One `INSERT` into `ACMEINS.PREMIUMS` per policy: COVERAGE_SEQ 1, TERM_EFFECTIVE/EXPIRY_DATE from the policy,
BASE_RATE, TERRITORY/CLASS/EXPERIENCE/SCHEDULE factors 1.0000, DISCOUNT_PCT 0.00, SURCHARGE_AMT, TAX_AMT,
TOTAL_PREMIUM, INSTALLMENT_CODE 'AN', CALC_DATE = run date, CALC_BY 'PREMBAT'.
Insert success → `policiesUpdated += 1`; failure (e.g. duplicate key on a same-day rerun, as in the legacy job) → `policiesError += 1`.
`returnCode` = 4 if `policiesError > 0`, else 0.

## PREMRPT report (LRECL=132, RECFM=FB)

Every line is exactly 132 characters (right-padded with spaces), lines separated by `\n`:

1. `ACME INSURANCE - PREMIUM BATCH CALCULATION RUN DATE: YYYYMMDD`
2. 132 × `-`
3. per policy: `<POLICY-NUMBER(12)> PREMIUM: <final>` with final as 9 integer digits zero-padded, `.`, 2 decimals (e.g. `000001267.00`)
4. 132 × `=`
5. `TOTAL POLICIES READ:    nnnnnnn` (PIC 9(07), zero-padded)
6. `TOTAL POLICIES UPDATED: nnnnnnn`
7. `TOTAL ERRORS:           nnnnnnn`

Note: the legacy program STRINGs a COMP-3 S9(09)V99 field; the port uses its display form with an explicit decimal point.
Full example: `contract/latest-run.example.txt`.

## Dashboard (B)

- Plain HTML/JS/CSS, no build step, same-origin relative URLs (`api/v1/premium-batch/...`).
- Summary cards: policies read, updated, errors, return code, total final premium. Show `runId`, `runDate`, `status`.
- Results table: policy number, type, base, territory, class, experience mod, tax, surcharge, final.
- **Run premium batch** button: `POST runs`, then re-fetch `runs/latest` and re-render.
- **View legacy report** link → `api/v1/premium-batch/runs/latest/report` (opens the text/plain report).
- Empty state when `runs/latest` returns 404 (Run button still visible, report link hidden).
- Mock: until A lands, the data source reads `static/mock/latest-run.json` (contract-shaped). Keep the mock switch in one
  place in `app.js` so the parent can delete it cleanly.
