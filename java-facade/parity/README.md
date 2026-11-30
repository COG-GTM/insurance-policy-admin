# Facade parity harness

Captures status code, content type and JSON body (volatile values replaced by
their JSON type) of the read API and `/manage/health`, plus the HTTP status of
the management/admin URLs, from a running facade booted with the `local` (H2)
profile.

```bash
# before: build on the old JDK and record parity/baseline
./parity/run.sh target/pas-facade-1.0.0.jar /usr/lib/jvm/java-8-openjdk-amd64 parity/baseline
# after: build on the new JDK and record parity/after, then diff
./parity/run.sh target/pas-facade-1.0.0.jar /usr/lib/jvm/java-21-openjdk-amd64 parity/after
diff -u parity/baseline/responses.json parity/after/responses.json
```

`parity/baseline/` was recorded from the Java 8 / Spring Boot 1.5.22 build.
