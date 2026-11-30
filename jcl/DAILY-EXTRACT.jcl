//POLEXT   JOB (ACME,PAS),'DAILY POLICY EXTRACT',
//         CLASS=A,MSGCLASS=X,MSGLEVEL=(1,1),
//         NOTIFY=&SYSUID,TIME=(,30)
//*******************************************************************
//* DAILY-EXTRACT.JCL - Nightly Policy Data Extract to Claims
//* System:   Policy Administration System (PAS)
//* Schedule: Daily at 23:00 EST (CA-7 Job# PAS0100)
//* Author:   J. Henderson
//* Date:     1998-09-01
//* Modified: 2005-03-15 - Added Claims system extract
//*           2012-11-01 - Added encryption step (regulatory)
//*           2026-11-30 - STEP030 FTP replaced by SFTP with a
//*                        dedicated Claims account
//*
//* Extracts active policy data from DB2 and creates flat files
//* for consumption by Claims Engine (VB6 batch import) and
//* Broker Portal (linked server refresh).
//*
//* OUTPUT FILES:
//*   ACME.PAS.EXTRACT.POLICY.DAILY    - Policy header extract
//*   ACME.PAS.EXTRACT.COVERAGE.DAILY  - Coverage detail extract
//*   ACME.PAS.EXTRACT.CUSTOMER.DAILY  - Customer data extract
//*
//* DEPENDENCIES: DB2 subsystem DBPD must be active
//*******************************************************************
//*
//JOBLIB   DD DSN=ACME.PAS.LOADLIB,DISP=SHR
//         DD DSN=DB2.V12.SDSNLOAD,DISP=SHR
//*
//*-------------------------------------------------------------------
//* STEP010 - Extract policy headers from DB2
//*-------------------------------------------------------------------
//STEP010  EXEC PGM=IKJEFT01,DYNAMNBR=20
//STEPLIB  DD DSN=DB2.V12.SDSNLOAD,DISP=SHR
//SYSTSPRT DD SYSOUT=*
//SYSPRINT DD SYSOUT=*
//SYSUDUMP DD SYSOUT=*
//POLOUT   DD DSN=ACME.PAS.EXTRACT.POLICY.DAILY,
//         DISP=(NEW,CATLG,DELETE),
//         UNIT=SYSDA,SPACE=(CYL,(50,10),RLSE),
//         DCB=(RECFM=FB,LRECL=200,BLKSIZE=0)
//SYSTSIN  DD *
  DSN SYSTEM(DBPD)
  RUN PROGRAM(DSNTEP2) PLAN(DSNTEP12) -
      LIB('ACME.PAS.LOADLIB')
  END
/*
//SYSIN    DD *
  SELECT POLICY_NUMBER, POLICY_TYPE, POLICY_STATUS,
         EFFECTIVE_DATE, EXPIRY_DATE,
         POLICYHOLDER_ID, AGENT_CODE, BRANCH_CODE,
         TOTAL_PREMIUM, DEDUCTIBLE, COVERAGE_LIMIT,
         UW_STATUS, RISK_SCORE
  FROM POLICIES
  WHERE POLICY_STATUS IN ('AC', 'PN')
    AND LAST_UPDATED >= CURRENT DATE - 1 DAY
  ORDER BY POLICY_NUMBER;
/*
//*
//*-------------------------------------------------------------------
//* STEP020 - Extract coverage details
//*-------------------------------------------------------------------
//STEP020  EXEC PGM=IKJEFT01,DYNAMNBR=20,
//         COND=(4,LT,STEP010)
//STEPLIB  DD DSN=DB2.V12.SDSNLOAD,DISP=SHR
//SYSTSPRT DD SYSOUT=*
//COVOUT   DD DSN=ACME.PAS.EXTRACT.COVERAGE.DAILY,
//         DISP=(NEW,CATLG,DELETE),
//         UNIT=SYSDA,SPACE=(CYL,(30,10),RLSE),
//         DCB=(RECFM=FB,LRECL=150,BLKSIZE=0)
//SYSTSIN  DD *
  DSN SYSTEM(DBPD)
  RUN PROGRAM(DSNTEP2) PLAN(DSNTEP12)
  END
/*
//SYSIN    DD *
  SELECT POLICY_NUMBER, SEQUENCE_NUM, COVERAGE_TYPE,
         DESCRIPTION, COVERAGE_LIMIT, DEDUCTIBLE,
         PREMIUM, EFFECTIVE_DATE, EXPIRY_DATE, STATUS
  FROM COVERAGES
  WHERE STATUS = 'AC'
  ORDER BY POLICY_NUMBER, SEQUENCE_NUM;
/*
//*
//*-------------------------------------------------------------------
//* STEP030 - SFTP extract files to Claims server
//*   Encrypted transfer (SSH/SFTP) via BPXBATCH + z/OS OpenSSH.
//*   Remote account: PASXCLM - dedicated to this feed, key auth
//*   only, no shell (internal-sftp), write/put only into
//*   /claims/import; list, read, rename and remove are denied.
//*   Client key: RACF key ring label set in the claims-only
//*   zos_user_ssh_config (IdentityKeyRingLabel), managed by
//*   mainframe security; no key material in this member.
//*   Host key: pinned in the PAS known_hosts file below;
//*   StrictHostKeyChecking=yes, so an unknown or changed host key
//*   fails the step. BatchMode=yes: no interactive prompts.
//*   Only that file is trusted (global known_hosts is ignored).
//*   Files are staged as text in a new per-run mode-700 zFS
//*   directory, converted to ASCII by sftp and removed on exit.
//*-------------------------------------------------------------------
//STEP030  EXEC PGM=BPXBATCH,
//         COND=(4,LT)
//STDOUT   DD SYSOUT=*
//STDERR   DD SYSOUT=*
//SYSPRINT DD SYSOUT=*
//STDENV   DD *
_ZOS_USER_SSH_CONFIG=/etc/pas/ssh/claims/zos_user_ssh_config
/*
//STDPARM  DD *
SH set -e; umask 077;
 P=/var/pas/xfer/claims; mkdir -p "$P";
 W="$P/run.$(date +%Y%m%d%H%M%S).$$";
 mkdir -m 700 "$W";
 trap 'rm -rf "$W"' EXIT;
 cp -T "//'ACME.PAS.EXTRACT.POLICY.DAILY'" "$W/policy_extract.dat";
 cp -T "//'ACME.PAS.EXTRACT.COVERAGE.DAILY'" "$W/coverage_extract.dat";
 printf '%s\n' ascii
 "put $W/policy_extract.dat /claims/import/policy_extract.dat"
 "put $W/coverage_extract.dat /claims/import/coverage_extract.dat"
 quit |
 sftp -b - -o BatchMode=yes -o StrictHostKeyChecking=yes
 -o UserKnownHostsFile=/etc/pas/ssh/known_hosts
 -o GlobalKnownHostsFile=/dev/null
 PASXCLM@CLAIMSRV.ACME.LOCAL
/*
//*
