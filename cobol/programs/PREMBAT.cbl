       IDENTIFICATION DIVISION.
       PROGRAM-ID. PREMBAT.
      ******************************************************************
      * PREMBAT - Premium Calculation Batch Program
      * System:   Policy Administration System (PAS)
      * Author:   M. Kowalski
      * Date:     1998-07-01
      * Modified: 2003-01-15 - Added territory rating factors
      *           2010-04-01 - Added experience modification
      *           2019-11-15 - Added regulatory surcharges
      *           2026-11-30 - Base rates and territory factors read
      *                        from DB2 (BASE_RATES, TERRITORY_FACTORS)
      *
      * Batch program to calculate premiums for all active policies.
      * Reads policy and coverage data, applies rating factors,
      * experience mods, and surcharges. Writes to PREMIUMS table.
      * Called by JCL job PREMIUM-BATCH.jcl.
      *
      * NOTE: This is a batch program - NO CICS commands.
      * Runs in z/OS batch region.
      ******************************************************************
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT PREMIUM-REPORT
               ASSIGN TO PREMRPT
               ORGANIZATION IS SEQUENTIAL
               FILE STATUS IS WS-FILE-STATUS.
       DATA DIVISION.
       FILE SECTION.
       FD  PREMIUM-REPORT
           RECORDING MODE IS F
           BLOCK CONTAINS 0 RECORDS
           RECORD CONTAINS 132 CHARACTERS.
       01  PREMIUM-REPORT-REC         PIC X(132).

       WORKING-STORAGE SECTION.
       01  WS-PROGRAM-ID             PIC X(08) VALUE 'PREMBAT'.
       01  WS-FILE-STATUS            PIC X(02).
       01  WS-SQLCODE                PIC S9(09) COMP-5.
       01  WS-POLICIES-READ          PIC 9(07) VALUE 0.
       01  WS-POLICIES-UPDATED       PIC 9(07) VALUE 0.
       01  WS-POLICIES-ERROR         PIC 9(07) VALUE 0.
       01  WS-CURRENT-DATE           PIC 9(08).
       01  WS-CURRENT-DATE-X REDEFINES WS-CURRENT-DATE.
           05  WS-CUR-YYYY           PIC X(04).
           05  WS-CUR-MM             PIC X(02).
           05  WS-CUR-DD             PIC X(02).
       01  WS-RUN-DATE-ISO           PIC X(10).
       01  WS-SQL-STEP               PIC X(20).
       01  WS-SQLCODE-DISP           PIC -(9)9.
       01  WS-COUNT-DISP             PIC Z(3)9.
       01  WS-RC-DISP                PIC Z9.
       01  WS-REPORT-LINE            PIC X(132).
       01  WS-RETURN-CODE            PIC S9(04) COMP VALUE 0.

       COPY POLICY-RECORD.
       COPY COVERAGE-RECORD.
       COPY PREMIUM-RECORD.

      * Rating factor tables - loaded from DB2 by 2000-LOAD-RATING-
      * TABLES with the rows in force on the run date.
      * WS-BR-MAX / WS-TERR-MAX must match the OCCURS limits below.
       01  WS-RATING-LIMITS.
           05  WS-BR-MAX             PIC S9(04) COMP VALUE 50.
           05  WS-TERR-MAX           PIC S9(04) COMP VALUE 1000.
       01  WS-BR-COUNT               PIC S9(04) COMP VALUE 0.
       01  WS-BR-SUB                 PIC S9(04) COMP VALUE 0.
       01  WS-TERR-COUNT             PIC S9(04) COMP VALUE 0.

      * Default rows: POLICY_TYPE '***' replaces the old WHEN OTHER
      * base rate; TERRITORY_CODE '******' is used for territories
      * without a row, and 1.0000 applies if that row is absent too.
       01  WS-RATING-DEFAULTS.
           05  WS-DEFAULT-POLICY-TYPE PIC X(03) VALUE '***'.
           05  WS-DEFAULT-TERR-CODE  PIC X(06) VALUE '******'.
           05  WS-NEUTRAL-TERR-FACTOR PIC S9(03)V9999 COMP-3
                                     VALUE 1.0000.
           05  WS-DEFAULT-BASE-RATE  PIC S9(07)V99 COMP-3 VALUE 0.
           05  WS-DEFAULT-TERR-FACTOR PIC S9(03)V9999 COMP-3
                                     VALUE 1.0000.
           05  WS-DEFAULT-RATE-SW    PIC X(01) VALUE 'N'.
               88  DEFAULT-RATE-LOADED         VALUE 'Y'.

       01  WS-BASE-RATE-TABLE.
           05  WS-BR-ENTRY OCCURS 50 TIMES.
               10  WS-BR-POLICY-TYPE PIC X(03).
               10  WS-BR-RATE        PIC S9(07)V99 COMP-3.

       01  WS-TERRITORY-TABLE.
           05  WS-TERR-ENTRY OCCURS 1 TO 1000 TIMES
                   DEPENDING ON WS-TERR-COUNT
                   ASCENDING KEY IS WS-TERR-CODE
                   INDEXED BY WS-TERR-IDX.
               10  WS-TERR-CODE      PIC X(06).
               10  WS-TERR-FACTOR    PIC S9(03)V9999 COMP-3.

      * DB2 host variables for the rating cursors
       01  HV-BR-POLICY-TYPE         PIC X(03).
       01  HV-BR-RATE                PIC S9(07)V99 COMP-3.
       01  HV-TERR-CODE              PIC X(06).
       01  HV-TERR-FACTOR            PIC S9(03)V9999 COMP-3.
      * Null indicator for COVERAGES.RATING_TERRITORY (outer join)
       01  HV-COV-TERR-IND           PIC S9(04) COMP.

       01  WS-CLASS-TABLE.
           05  WS-CLASS-ENTRY OCCURS 200 TIMES.
               10  WS-CLS-CODE       PIC X(05).
               10  WS-CLS-FACTOR     PIC S9(03)V9999 COMP-3.

       01  WS-CALC-FIELDS.
           05  WS-BASE-PREMIUM       PIC S9(09)V99 COMP-3.
           05  WS-TERR-FACTOR-USED   PIC S9(03)V9999 COMP-3.
           05  WS-TERR-PREMIUM       PIC S9(09)V99 COMP-3.
           05  WS-CLASS-PREMIUM      PIC S9(09)V99 COMP-3.
           05  WS-MOD-PREMIUM        PIC S9(09)V99 COMP-3.
           05  WS-TAX-AMOUNT         PIC S9(07)V99 COMP-3.
           05  WS-SURCHARGE          PIC S9(07)V99 COMP-3.
           05  WS-FINAL-PREMIUM      PIC S9(09)V99 COMP-3.

      * Hardcoded tax rate - TODO: make state-specific
       01  WS-TAX-RATE               PIC S9(01)V9999 COMP-3
           VALUE 0.0350.

           EXEC SQL INCLUDE SQLCA END-EXEC.

       PROCEDURE DIVISION.
       0000-MAIN-LOGIC.
           PERFORM 1000-INITIALIZE
           PERFORM 2000-LOAD-RATING-TABLES
           PERFORM 3000-PROCESS-POLICIES
           PERFORM 4000-WRITE-SUMMARY
           PERFORM 9999-TERMINATE
           STOP RUN.

       1000-INITIALIZE.
           ACCEPT WS-CURRENT-DATE FROM DATE YYYYMMDD
           OPEN OUTPUT PREMIUM-REPORT
           IF WS-FILE-STATUS NOT = '00'
               DISPLAY 'ERROR OPENING REPORT FILE: ' WS-FILE-STATUS
               MOVE 16 TO WS-RETURN-CODE
               STOP RUN
           END-IF
           MOVE SPACES TO WS-REPORT-LINE
           STRING 'ACME INSURANCE - PREMIUM BATCH CALCULATION'
                  ' RUN DATE: ' WS-CURRENT-DATE
               DELIMITED BY SIZE INTO WS-REPORT-LINE
           WRITE PREMIUM-REPORT-REC FROM WS-REPORT-LINE
           MOVE ALL '-' TO WS-REPORT-LINE
           WRITE PREMIUM-REPORT-REC FROM WS-REPORT-LINE
           .

       2000-LOAD-RATING-TABLES.
           MOVE SPACES TO WS-RUN-DATE-ISO
           STRING WS-CUR-YYYY '-' WS-CUR-MM '-' WS-CUR-DD
               DELIMITED BY SIZE INTO WS-RUN-DATE-ISO
           PERFORM 2100-LOAD-BASE-RATES
           PERFORM 2200-LOAD-TERRITORY-FACTORS
           MOVE WS-BR-COUNT TO WS-COUNT-DISP
           DISPLAY 'PREMBAT: BASE RATES LOADED:        ' WS-COUNT-DISP
                   ' (IN FORCE ON ' WS-RUN-DATE-ISO ')'
           MOVE WS-TERR-COUNT TO WS-COUNT-DISP
           DISPLAY 'PREMBAT: TERRITORY FACTORS LOADED: ' WS-COUNT-DISP
                   ' (IN FORCE ON ' WS-RUN-DATE-ISO ')'
           .

       2100-LOAD-BASE-RATES.
      *    One row per policy type: the latest rate effective on or
      *    before the run date
           EXEC SQL
               DECLARE BR_CURSOR CURSOR FOR
               SELECT B.POLICY_TYPE, B.BASE_RATE
               FROM BASE_RATES B
               WHERE B.EFFECTIVE_DATE =
                     (SELECT MAX(B2.EFFECTIVE_DATE)
                      FROM BASE_RATES B2
                      WHERE B2.POLICY_TYPE = B.POLICY_TYPE
                        AND B2.EFFECTIVE_DATE <= :WS-RUN-DATE-ISO)
               ORDER BY B.POLICY_TYPE
           END-EXEC
           MOVE 'OPEN BR_CURSOR' TO WS-SQL-STEP
           EXEC SQL OPEN BR_CURSOR END-EXEC
           IF SQLCODE NOT = 0
               PERFORM 9900-SQL-ERROR
           END-IF
           MOVE 0 TO WS-BR-COUNT
           MOVE 'N' TO WS-DEFAULT-RATE-SW
           PERFORM 2110-FETCH-BASE-RATE
               UNTIL SQLCODE = 100
           MOVE 'CLOSE BR_CURSOR' TO WS-SQL-STEP
           EXEC SQL CLOSE BR_CURSOR END-EXEC
           IF SQLCODE NOT = 0
               PERFORM 9900-SQL-ERROR
           END-IF
           IF NOT DEFAULT-RATE-LOADED
               DISPLAY 'PREMBAT: NO DEFAULT BASE RATE (POLICY_TYPE '''
                       WS-DEFAULT-POLICY-TYPE ''') IN FORCE ON '
                       WS-RUN-DATE-ISO
               PERFORM 9910-RATING-TABLE-ERROR
           END-IF
           .

       2110-FETCH-BASE-RATE.
           MOVE 'FETCH BR_CURSOR' TO WS-SQL-STEP
           EXEC SQL
               FETCH BR_CURSOR
               INTO :HV-BR-POLICY-TYPE, :HV-BR-RATE
           END-EXEC
           EVALUATE SQLCODE
               WHEN 0
                   IF WS-BR-COUNT >= WS-BR-MAX
                       MOVE WS-BR-MAX TO WS-COUNT-DISP
                       DISPLAY 'PREMBAT: BASE_RATES HAS MORE THAN '
                               WS-COUNT-DISP ' POLICY TYPES IN FORCE'
                       PERFORM 9910-RATING-TABLE-ERROR
                   END-IF
                   ADD 1 TO WS-BR-COUNT
                   MOVE HV-BR-POLICY-TYPE
                     TO WS-BR-POLICY-TYPE(WS-BR-COUNT)
                   MOVE HV-BR-RATE TO WS-BR-RATE(WS-BR-COUNT)
                   IF HV-BR-POLICY-TYPE = WS-DEFAULT-POLICY-TYPE
                       MOVE HV-BR-RATE TO WS-DEFAULT-BASE-RATE
                       SET DEFAULT-RATE-LOADED TO TRUE
                   END-IF
               WHEN 100
                   CONTINUE
               WHEN OTHER
                   PERFORM 9900-SQL-ERROR
           END-EVALUATE
           .

       2200-LOAD-TERRITORY-FACTORS.
      *    One row per territory: the latest factor effective on or
      *    before the run date. Rows must arrive in ascending
      *    TERRITORY_CODE order for SEARCH ALL in 3220.
           EXEC SQL
               DECLARE TERR_CURSOR CURSOR FOR
               SELECT T.TERRITORY_CODE, T.RATING_FACTOR
               FROM TERRITORY_FACTORS T
               WHERE T.EFFECTIVE_DATE =
                     (SELECT MAX(T2.EFFECTIVE_DATE)
                      FROM TERRITORY_FACTORS T2
                      WHERE T2.TERRITORY_CODE = T.TERRITORY_CODE
                        AND T2.EFFECTIVE_DATE <= :WS-RUN-DATE-ISO)
               ORDER BY T.TERRITORY_CODE
           END-EXEC
           MOVE 'OPEN TERR_CURSOR' TO WS-SQL-STEP
           EXEC SQL OPEN TERR_CURSOR END-EXEC
           IF SQLCODE NOT = 0
               PERFORM 9900-SQL-ERROR
           END-IF
           MOVE 0 TO WS-TERR-COUNT
           MOVE WS-NEUTRAL-TERR-FACTOR TO WS-DEFAULT-TERR-FACTOR
           PERFORM 2210-FETCH-TERRITORY-FACTOR
               UNTIL SQLCODE = 100
           MOVE 'CLOSE TERR_CURSOR' TO WS-SQL-STEP
           EXEC SQL CLOSE TERR_CURSOR END-EXEC
           IF SQLCODE NOT = 0
               PERFORM 9900-SQL-ERROR
           END-IF
           .

       2210-FETCH-TERRITORY-FACTOR.
           MOVE 'FETCH TERR_CURSOR' TO WS-SQL-STEP
           EXEC SQL
               FETCH TERR_CURSOR
               INTO :HV-TERR-CODE, :HV-TERR-FACTOR
           END-EXEC
           EVALUATE SQLCODE
               WHEN 0
                   IF WS-TERR-COUNT >= WS-TERR-MAX
                       MOVE WS-TERR-MAX TO WS-COUNT-DISP
                       DISPLAY 'PREMBAT: TERRITORY_FACTORS HAS MORE '
                               'THAN ' WS-COUNT-DISP
                               ' TERRITORIES IN FORCE'
                       PERFORM 9910-RATING-TABLE-ERROR
                   END-IF
                   IF WS-TERR-COUNT > 0
                      AND HV-TERR-CODE NOT > WS-TERR-CODE(WS-TERR-COUNT)
                       DISPLAY 'PREMBAT: TERRITORY_FACTORS NOT IN '
                               'ASCENDING ORDER AT ' HV-TERR-CODE
                       PERFORM 9910-RATING-TABLE-ERROR
                   END-IF
                   ADD 1 TO WS-TERR-COUNT
                   MOVE HV-TERR-CODE   TO WS-TERR-CODE(WS-TERR-COUNT)
                   MOVE HV-TERR-FACTOR TO WS-TERR-FACTOR(WS-TERR-COUNT)
                   IF HV-TERR-CODE = WS-DEFAULT-TERR-CODE
                       MOVE HV-TERR-FACTOR TO WS-DEFAULT-TERR-FACTOR
                   END-IF
               WHEN 100
                   CONTINUE
               WHEN OTHER
                   PERFORM 9900-SQL-ERROR
           END-EVALUATE
           .

       3000-PROCESS-POLICIES.
      *    Rating territory comes from coverage 1, the coverage the
      *    PREMIUMS row is written for (see 3300)
           EXEC SQL
               DECLARE POL_CURSOR CURSOR FOR
               SELECT P.POLICY_NUMBER, P.POLICY_TYPE,
                      P.TOTAL_PREMIUM, P.DEDUCTIBLE,
                      P.COVERAGE_LIMIT,
                      P.EFFECTIVE_DATE, P.EXPIRY_DATE,
                      C.RATING_TERRITORY
               FROM POLICIES P
                    LEFT OUTER JOIN COVERAGES C
                      ON  C.POLICY_NUMBER = P.POLICY_NUMBER
                      AND C.SEQUENCE_NUM  = 1
               WHERE P.POLICY_STATUS = 'AC'
               ORDER BY P.POLICY_NUMBER
           END-EXEC
           MOVE 'OPEN POL_CURSOR' TO WS-SQL-STEP
           EXEC SQL OPEN POL_CURSOR END-EXEC
           IF SQLCODE NOT = 0
               PERFORM 9900-SQL-ERROR
           END-IF
           PERFORM 3100-FETCH-POLICY
               UNTIL SQLCODE NOT = 0
           EXEC SQL CLOSE POL_CURSOR END-EXEC
           .

       3100-FETCH-POLICY.
           EXEC SQL
               FETCH POL_CURSOR
               INTO :POLICY-NUMBER, :POLICY-TYPE,
                    :POLICY-TOTAL-PREMIUM, :POLICY-DEDUCTIBLE,
                    :POLICY-LIMIT,
                    :POLICY-EFFECTIVE-DATE, :POLICY-EXPIRY-DATE,
                    :COV-RATING-TERRITORY :HV-COV-TERR-IND
           END-EXEC
           IF SQLCODE = 0
               IF HV-COV-TERR-IND < 0
                   MOVE SPACES TO COV-RATING-TERRITORY
               END-IF
               ADD 1 TO WS-POLICIES-READ
               PERFORM 3200-CALCULATE-PREMIUM
               PERFORM 3300-WRITE-PREMIUM-RECORD
           END-IF
           .

       3200-CALCULATE-PREMIUM.
      *    Base rate lookup by policy type (BASE_RATES)
           PERFORM 3210-LOOKUP-BASE-RATE

      *    Apply territory factor (TERRITORY_FACTORS)
           PERFORM 3220-LOOKUP-TERRITORY-FACTOR
           COMPUTE WS-TERR-PREMIUM =
               WS-BASE-PREMIUM * WS-TERR-FACTOR-USED

      *    Apply class factor
           COMPUTE WS-CLASS-PREMIUM =
               WS-TERR-PREMIUM * 1.00

      *    Apply experience modification
           COMPUTE WS-MOD-PREMIUM =
               WS-CLASS-PREMIUM * 1.00

      *    Calculate tax
           COMPUTE WS-TAX-AMOUNT =
               WS-MOD-PREMIUM * WS-TAX-RATE

      *    Surcharge (regulatory - flat $25 per policy)
           MOVE 25.00 TO WS-SURCHARGE

      *    Final premium
           COMPUTE WS-FINAL-PREMIUM =
               WS-MOD-PREMIUM + WS-TAX-AMOUNT + WS-SURCHARGE
           .

       3210-LOOKUP-BASE-RATE.
      *    Rate for the policy type, else the default ('***') rate
           MOVE WS-DEFAULT-BASE-RATE TO WS-BASE-PREMIUM
           PERFORM VARYING WS-BR-SUB FROM 1 BY 1
                   UNTIL WS-BR-SUB > WS-BR-COUNT
               IF WS-BR-POLICY-TYPE(WS-BR-SUB) = POLICY-TYPE
                   MOVE WS-BR-RATE(WS-BR-SUB) TO WS-BASE-PREMIUM
                   MOVE WS-BR-COUNT TO WS-BR-SUB
               END-IF
           END-PERFORM
           .

       3220-LOOKUP-TERRITORY-FACTOR.
      *    Factor for the territory, else the default ('******') row
      *    (also when the coverage has no territory), else 1.0000
           MOVE WS-DEFAULT-TERR-FACTOR TO WS-TERR-FACTOR-USED
           IF WS-TERR-COUNT > 0
              AND COV-RATING-TERRITORY NOT = SPACES
               SEARCH ALL WS-TERR-ENTRY
                   AT END
                       CONTINUE
                   WHEN WS-TERR-CODE(WS-TERR-IDX) = COV-RATING-TERRITORY
                       MOVE WS-TERR-FACTOR(WS-TERR-IDX)
                         TO WS-TERR-FACTOR-USED
               END-SEARCH
           END-IF
           .

       3300-WRITE-PREMIUM-RECORD.
           MOVE POLICY-NUMBER TO PREM-POLICY-NUMBER
           MOVE 1             TO PREM-COVERAGE-SEQ
           MOVE POLICY-EFFECTIVE-DATE TO PREM-TERM-EFF-DATE
           MOVE POLICY-EXPIRY-DATE    TO PREM-TERM-EXP-DATE
           MOVE WS-BASE-PREMIUM       TO PREM-BASE-RATE
           MOVE WS-TERR-FACTOR-USED   TO PREM-TERRITORY-FACTOR
           MOVE WS-TAX-AMOUNT         TO PREM-TAX-AMT
           MOVE WS-SURCHARGE          TO PREM-SURCHARGE-AMT
           MOVE WS-FINAL-PREMIUM      TO PREM-TOTAL-PREMIUM
           MOVE WS-CURRENT-DATE       TO PREM-CALC-DATE
           MOVE 'PREMBAT'             TO PREM-CALC-BY

           EXEC SQL
               INSERT INTO PREMIUMS
               (POLICY_NUMBER, COVERAGE_SEQ,
                TERM_EFFECTIVE_DATE, TERM_EXPIRY_DATE,
                BASE_RATE, TERRITORY_FACTOR, CLASS_FACTOR,
                EXPERIENCE_MOD, SCHEDULE_MOD,
                DISCOUNT_PCT, SURCHARGE_AMT, TAX_AMT,
                TOTAL_PREMIUM, INSTALLMENT_CODE,
                CALC_DATE, CALC_BY)
               VALUES
               (:PREM-POLICY-NUMBER, :PREM-COVERAGE-SEQ,
                :PREM-TERM-EFF-DATE, :PREM-TERM-EXP-DATE,
                :PREM-BASE-RATE, :PREM-TERRITORY-FACTOR, 1.0000,
                1.0000, 1.0000,
                0.00, :PREM-SURCHARGE-AMT, :PREM-TAX-AMT,
                :PREM-TOTAL-PREMIUM, 'AN',
                :PREM-CALC-DATE, :PREM-CALC-BY)
           END-EXEC
           IF SQLCODE = 0
               ADD 1 TO WS-POLICIES-UPDATED
           ELSE
               ADD 1 TO WS-POLICIES-ERROR
           END-IF

      *    Write report line
           MOVE SPACES TO WS-REPORT-LINE
           STRING POLICY-NUMBER ' PREMIUM: '
                  WS-FINAL-PREMIUM
               DELIMITED BY SIZE INTO WS-REPORT-LINE
           WRITE PREMIUM-REPORT-REC FROM WS-REPORT-LINE
           .

       4000-WRITE-SUMMARY.
           MOVE SPACES TO WS-REPORT-LINE
           MOVE ALL '=' TO WS-REPORT-LINE
           WRITE PREMIUM-REPORT-REC FROM WS-REPORT-LINE
           MOVE SPACES TO WS-REPORT-LINE
           STRING 'TOTAL POLICIES READ:    ' WS-POLICIES-READ
               DELIMITED BY SIZE INTO WS-REPORT-LINE
           WRITE PREMIUM-REPORT-REC FROM WS-REPORT-LINE
           MOVE SPACES TO WS-REPORT-LINE
           STRING 'TOTAL POLICIES UPDATED: ' WS-POLICIES-UPDATED
               DELIMITED BY SIZE INTO WS-REPORT-LINE
           WRITE PREMIUM-REPORT-REC FROM WS-REPORT-LINE
           MOVE SPACES TO WS-REPORT-LINE
           STRING 'TOTAL ERRORS:           ' WS-POLICIES-ERROR
               DELIMITED BY SIZE INTO WS-REPORT-LINE
           WRITE PREMIUM-REPORT-REC FROM WS-REPORT-LINE
           .

       9999-TERMINATE.
           CLOSE PREMIUM-REPORT
           IF WS-POLICIES-ERROR > 0
               MOVE 4 TO WS-RETURN-CODE
           END-IF
           MOVE WS-RETURN-CODE TO RETURN-CODE
           .

       9900-SQL-ERROR.
           MOVE SQLCODE TO WS-SQLCODE
           MOVE WS-SQLCODE TO WS-SQLCODE-DISP
           DISPLAY 'PREMBAT: DB2 ERROR ON ' WS-SQL-STEP
                   ' SQLCODE=' WS-SQLCODE-DISP
           MOVE 12 TO WS-RETURN-CODE
           PERFORM 9990-ABORT-RUN
           .

       9910-RATING-TABLE-ERROR.
           MOVE 16 TO WS-RETURN-CODE
           PERFORM 9990-ABORT-RUN
           .

       9990-ABORT-RUN.
           MOVE WS-RETURN-CODE TO WS-RC-DISP
           MOVE SPACES TO WS-REPORT-LINE
           STRING 'RUN ABORTED - SEE SYSOUT - RETURN CODE ' WS-RC-DISP
               DELIMITED BY SIZE INTO WS-REPORT-LINE
           WRITE PREMIUM-REPORT-REC FROM WS-REPORT-LINE
           CLOSE PREMIUM-REPORT
           MOVE WS-RETURN-CODE TO RETURN-CODE
           STOP RUN
           .
