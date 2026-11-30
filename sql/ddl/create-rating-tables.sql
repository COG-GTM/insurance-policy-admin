------------------------------------------------------------------------
-- Policy Administration System (PAS) - DB2 v12 for z/OS
-- DDL Script: Rating reference tables read by PREMBAT
--
-- Replaces the base rates that were hardcoded in PREMBAT paragraph
-- 3200-CALCULATE-PREMIUM (README Known Limitation #2). Territory
-- factors use the existing ACMEINS.TERRITORY_FACTORS table
-- (create-tables.sql); seed rows for both tables are in
-- sql/data/seed-rating-factors.sql.
--
-- Database:   DBPD (Production)
-- Schema:     ACMEINS
-- Tablespace: PASTS01 (created in create-tables.sql)
------------------------------------------------------------------------

------------------------------------------------------------------------
-- BASE_RATES - Annual base rate by policy type, effective dated
--
-- PREMBAT uses, per POLICY_TYPE, the row with the latest
-- EFFECTIVE_DATE <= run date. POLICY_TYPE '***' is the default rate
-- for any policy type without its own row (the old WHEN OTHER branch).
-- BASE_RATE has the same precision as the PREMBAT calculation field
-- WS-BASE-PREMIUM (PIC S9(09)V99), so no rounding is introduced.
-- Rate changes are made by inserting a new row with a later
-- EFFECTIVE_DATE; existing rows are not updated.
------------------------------------------------------------------------
CREATE TABLE ACMEINS.BASE_RATES (
    POLICY_TYPE         CHAR(3)         NOT NULL,
    EFFECTIVE_DATE      DATE            NOT NULL,
    BASE_RATE           DECIMAL(9,2)    NOT NULL,
    DESCRIPTION         VARCHAR(40),
    LAST_UPDATED        TIMESTAMP       NOT NULL DEFAULT CURRENT TIMESTAMP,
    UPDATED_BY          CHAR(8)         NOT NULL DEFAULT 'SYSTEM',
    CONSTRAINT PK_BASE_RATES PRIMARY KEY
        (POLICY_TYPE, EFFECTIVE_DATE),
    CONSTRAINT CK_BASE_RATES_RATE CHECK (BASE_RATE > 0)
) IN ACMEDB.PASTS01;

COMMIT;
