.PHONY: compat compat-static compat-api compat-build test-renewal-dates

compat: compat-static compat-build compat-api test-renewal-dates

compat-static:
	python3 compat/check_schema.py
	python3 compat/check_layouts.py
	python3 compat/check_security.py

compat-build:
	./compat/build_modules.sh

compat-api:
	./compat/api/run_facade.sh

test-renewal-dates:
	@set -eu; tmp=$$(mktemp -d); trap 'rm -rf "$$tmp"' EXIT; \
	cobc -x -std=ibm -Wcolumn-overflow -I cobol/copybooks \
		-o "$$tmp/renewal-date-test" compat/POLRNW-date-test.cbl; \
	"$$tmp/renewal-date-test"
