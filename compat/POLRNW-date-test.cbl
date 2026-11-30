       IDENTIFICATION DIVISION.
       PROGRAM-ID. POLRNW-DATE-TEST.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       COPY POLICY-RECORD.
       01  WS-NEW-EXPIRY-DATE        PIC 9(08).
       01  WS-RENEWAL-YEAR           PIC 9(04).
       01  WS-CASE-INDEX             PIC 9(02) COMP.
       01  WS-FAILURES               PIC 9(02) VALUE ZERO.
       01  WS-CASES.
           05  FILLER               PIC X(16) VALUE '2024022920250228'.
           05  FILLER               PIC X(16) VALUE '1899022819000228'.
           05  FILLER               PIC X(16) VALUE '1900022819010228'.
           05  FILLER               PIC X(16) VALUE '1999022820000228'.
           05  FILLER               PIC X(16) VALUE '2000022920010228'.
           05  FILLER               PIC X(16) VALUE '2099022821000228'.
           05  FILLER               PIC X(16) VALUE '2024022820250228'.
           05  FILLER               PIC X(16) VALUE '2023030120240301'.
           05  FILLER               PIC X(16) VALUE '2024013120250131'.
           05  FILLER               PIC X(16) VALUE '2024043020250430'.
           05  FILLER               PIC X(16) VALUE '2024123120251231'.
       01  WS-CASE-TABLE REDEFINES WS-CASES.
           05  WS-CASE OCCURS 11 TIMES.
               10  WS-OLD-EXPIRY     PIC 9(08).
               10  WS-WANT-EXPIRY    PIC 9(08).

       PROCEDURE DIVISION.
       0000-MAIN-LOGIC.
           PERFORM VARYING WS-CASE-INDEX FROM 1 BY 1
               UNTIL WS-CASE-INDEX > 11
               PERFORM 1000-CHECK-RENEWAL-DATES
           END-PERFORM
           DISPLAY 'Renewal date failures: ' WS-FAILURES
           MOVE WS-FAILURES TO RETURN-CODE
           GOBACK
           .

       1000-CHECK-RENEWAL-DATES.
           MOVE WS-OLD-EXPIRY(WS-CASE-INDEX) TO POLICY-EXPIRY-DATE
           MOVE ZERO TO POLICY-EFFECTIVE-DATE
           PERFORM 6100-CALCULATE-RENEWAL-DATES
           IF POLICY-EFFECTIVE-DATE = WS-OLD-EXPIRY(WS-CASE-INDEX)
               AND POLICY-EXPIRY-DATE = WS-WANT-EXPIRY(WS-CASE-INDEX)
               DISPLAY 'PASS ' POLICY-EFFECTIVE-DATE ' -> '
                   POLICY-EXPIRY-DATE
           ELSE
               ADD 1 TO WS-FAILURES
               DISPLAY 'FAIL expected ' WS-OLD-EXPIRY(WS-CASE-INDEX)
                   ' -> ' WS-WANT-EXPIRY(WS-CASE-INDEX)
                   ', got ' POLICY-EFFECTIVE-DATE
                   ' -> ' POLICY-EXPIRY-DATE
           END-IF
           .

       COPY POLRNDAT.
