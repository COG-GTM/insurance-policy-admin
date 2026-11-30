# BatchRunResult contract (PAR-39)

Locked before the batch engine and dashboard were built; both code against it.

| Endpoint | Returns |
|---|---|
| `POST /api/v1/premium-batch/runs` | Runs PREMBAT over all `POLICY_STATUS = 'AC'` policies; `200` + `BatchRunResult`. `409` (problem+json) if a run is already in progress: the request is rejected, not queued |
| `GET /api/v1/premium-batch/runs/latest` | Last `BatchRunResult`, or `404` if no run yet |
| `GET /api/v1/premium-batch/runs/latest/report` | PREMRPT spool (`reportLines` joined by `\n`), `text/plain`; `404` if no run |

- Schema: [`batch-run-result.schema.json`](batch-run-result.schema.json)
- Example for the seeded H2 data: [`batch-run-result.example.json`](batch-run-result.example.json)

Report layout (132-char fixed records, right-padded): header `ACME INSURANCE - PREMIUM BATCH CALCULATION RUN DATE: yyyyMMdd`,
132 `-`, one `<POLICY-NUMBER> PREMIUM: <9 int digits>.<2 dp>` line per policy, 132 `=`, then the three
`TOTAL ...` counters as 7-digit zero-padded `PIC 9(07)` values.
