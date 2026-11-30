------------------------------------------------------------------------
-- Policy Administration System (PAS) - DB2 v12 for z/OS
-- Seed data: rating reference tables read by PREMBAT
--
-- Reproduces the values PREMBAT hardcoded before it became
-- table-driven, so premiums are unchanged:
--   base rates      AUT 850.00, HOM 1200.00, COM 5000.00, LIF 400.00,
--                   HLT 3500.00, any other type 1000.00
--   territory       1.0000 for every territory
--
-- Run once, after sql/ddl/create-rating-tables.sql and before the
-- first run of the table-driven PREMBAT.
--
-- Schema:     ACMEINS
------------------------------------------------------------------------

------------------------------------------------------------------------
-- Pre-deploy check: PREMBAT previously ignored TERRITORY_FACTORS and
-- always applied 1.0000. Any row returned here would change premiums
-- once PREMBAT reads the table; resolve with the rating team first.
--
--   SELECT T.TERRITORY_CODE, T.EFFECTIVE_DATE, T.RATING_FACTOR
--     FROM ACMEINS.TERRITORY_FACTORS T
--    WHERE T.RATING_FACTOR <> 1.0000
--      AND T.EFFECTIVE_DATE =
--          (SELECT MAX(T2.EFFECTIVE_DATE)
--             FROM ACMEINS.TERRITORY_FACTORS T2
--            WHERE T2.TERRITORY_CODE = T.TERRITORY_CODE
--              AND T2.EFFECTIVE_DATE <= CURRENT DATE);
------------------------------------------------------------------------

------------------------------------------------------------------------
-- BASE_RATES
-- '***' is the default rate for policy types without their own row.
------------------------------------------------------------------------
INSERT INTO ACMEINS.BASE_RATES
    (POLICY_TYPE, EFFECTIVE_DATE, BASE_RATE, DESCRIPTION, UPDATED_BY)
VALUES ('AUT', '1998-07-01',  850.00, 'Personal auto', 'PASSEED');

INSERT INTO ACMEINS.BASE_RATES
    (POLICY_TYPE, EFFECTIVE_DATE, BASE_RATE, DESCRIPTION, UPDATED_BY)
VALUES ('HOM', '1998-07-01', 1200.00, 'Homeowners', 'PASSEED');

INSERT INTO ACMEINS.BASE_RATES
    (POLICY_TYPE, EFFECTIVE_DATE, BASE_RATE, DESCRIPTION, UPDATED_BY)
VALUES ('COM', '1998-07-01', 5000.00, 'Commercial', 'PASSEED');

INSERT INTO ACMEINS.BASE_RATES
    (POLICY_TYPE, EFFECTIVE_DATE, BASE_RATE, DESCRIPTION, UPDATED_BY)
VALUES ('LIF', '1998-07-01',  400.00, 'Life', 'PASSEED');

INSERT INTO ACMEINS.BASE_RATES
    (POLICY_TYPE, EFFECTIVE_DATE, BASE_RATE, DESCRIPTION, UPDATED_BY)
VALUES ('HLT', '1998-07-01', 3500.00, 'Health', 'PASSEED');

INSERT INTO ACMEINS.BASE_RATES
    (POLICY_TYPE, EFFECTIVE_DATE, BASE_RATE, DESCRIPTION, UPDATED_BY)
VALUES ('***', '1998-07-01', 1000.00, 'Default - all other policy types',
        'PASSEED');

------------------------------------------------------------------------
-- TERRITORY_FACTORS
-- Lookup rule in PREMBAT (territory = RATING_TERRITORY of coverage 1):
--   1. row for the territory in force on the run date, else
--   2. default row '******' in force on the run date (also used when
--      the coverage has no territory or there is no coverage 1), else
--   3. 1.0000.
-- Only the default row is seeded: every territory without its own row
-- rates at 1.0000, which is what PREMBAT applied before. Existing
-- TERRITORY_FACTORS rows are left untouched (see pre-deploy check).
------------------------------------------------------------------------
INSERT INTO ACMEINS.TERRITORY_FACTORS
    (TERRITORY_CODE, EFFECTIVE_DATE, RATING_FACTOR)
SELECT '******', '1998-07-01', 1.0000
  FROM SYSIBM.SYSDUMMY1
 WHERE NOT EXISTS
       (SELECT 1 FROM ACMEINS.TERRITORY_FACTORS
         WHERE TERRITORY_CODE = '******');

COMMIT;
