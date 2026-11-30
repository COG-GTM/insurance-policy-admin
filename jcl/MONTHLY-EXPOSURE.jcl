//MONEXP   JOB (ACME,PAS),'MONTHLY EXPOSURE EXTRACT',
//         CLASS=A,MSGCLASS=X,MSGLEVEL=(1,1),
//         NOTIFY=&SYSUID,TIME=(2,)
//*******************************************************************
//* MONTHLY-EXPOSURE.JCL - Monthly Exposure Data for Actuarial
//* System:   Policy Administration System (PAS)
//* Schedule: 1st of month at 02:00 EST (CA-7 Job# PAS0200)
//* Author:   M. Kowalski
//* Date:     1999-03-01
//* Modified: 2008-07-01 - Added catastrophe zone data
//*           2015-01-15 - Added cyber exposure fields
//*           2026-11-30 - STEP020 FTP replaced by SFTP with a
//*                        dedicated Actuarial account
//*
//* Extracts monthly exposure data for actuarial analysis.
//* Output is consumed by SAS programs for loss reserving
//* and pricing models.
//*
//* OUTPUT: ACME.PAS.EXPOSURE.MONTHLY.Dyymmdd
//*******************************************************************
//*
//JOBLIB   DD DSN=ACME.PAS.LOADLIB,DISP=SHR
//         DD DSN=DB2.V12.SDSNLOAD,DISP=SHR
//*
//* EXPDSN is resolved once at conversion, like the EXPOUT DSN, and
//* exported so STEP020 sends exactly the dataset STEP010 created.
// EXPORT SYMLIST=(EXPDSN)
// SET EXPDSN=ACME.PAS.EXPOSURE.MONTHLY.D&LYYMMDD
//*
//*-------------------------------------------------------------------
//* STEP010 - Generate exposure summary by line of business
//*-------------------------------------------------------------------
//STEP010  EXEC PGM=IKJEFT01,DYNAMNBR=20
//STEPLIB  DD DSN=DB2.V12.SDSNLOAD,DISP=SHR
//SYSTSPRT DD SYSOUT=*
//SYSPRINT DD SYSOUT=*
//EXPOUT   DD DSN=ACME.PAS.EXPOSURE.MONTHLY.D&LYYMMDD,
//         DISP=(NEW,CATLG,DELETE),
//         UNIT=SYSDA,SPACE=(CYL,(100,20),RLSE),
//         DCB=(RECFM=FB,LRECL=300,BLKSIZE=0)
//SYSTSIN  DD *
  DSN SYSTEM(DBPD)
  RUN PROGRAM(DSNTEP2) PLAN(DSNTEP12)
  END
/*
//SYSIN    DD *
  SELECT P.POLICY_TYPE,
         P.BRANCH_CODE,
         C.COVERAGE_TYPE,
         C.RATING_TERRITORY,
         C.CLASS_CODE,
         COUNT(*) AS POLICY_COUNT,
         SUM(C.COVERAGE_LIMIT) AS TOTAL_EXPOSURE,
         SUM(C.PREMIUM) AS TOTAL_PREMIUM,
         SUM(C.DEDUCTIBLE) AS TOTAL_DEDUCTIBLE
  FROM POLICIES P
  JOIN COVERAGES C
    ON P.POLICY_NUMBER = C.POLICY_NUMBER
  WHERE P.POLICY_STATUS = 'AC'
    AND C.STATUS = 'AC'
  GROUP BY P.POLICY_TYPE, P.BRANCH_CODE,
           C.COVERAGE_TYPE, C.RATING_TERRITORY,
           C.CLASS_CODE
  ORDER BY P.POLICY_TYPE, P.BRANCH_CODE;
/*
//*
//*-------------------------------------------------------------------
//* STEP020 - SFTP exposure file to actuarial shared drive
//*   Encrypted transfer (SSH/SFTP) via BPXBATCH + z/OS OpenSSH.
//*   Remote account: PASXACT - dedicated to this feed, key auth
//*   only, no shell (internal-sftp), write/put only into
//*   /actuarial/data; list, read, rename and remove are denied.
//*   Client key: RACF key ring label set in the actuarial-only
//*   zos_user_ssh_config (IdentityKeyRingLabel), managed by
//*   mainframe security; no key material in this member.
//*   Host key: pinned in the PAS known_hosts file below;
//*   StrictHostKeyChecking=yes, so an unknown or changed host key
//*   fails the step. BatchMode=yes: no interactive prompts.
//*   Only that file is trusted (global known_hosts is ignored).
//*   The file is staged as text in a new per-run mode-700 zFS
//*   directory, converted to ASCII by sftp and removed on exit.
//*   SYMBOLS=JCLONLY substitutes the exported EXPDSN (fixed at
//*   conversion) so the name matches the EXPOUT dataset.
//*-------------------------------------------------------------------
//STEP020  EXEC PGM=BPXBATCH,
//         COND=(4,LT,STEP010)
//STDOUT   DD SYSOUT=*
//STDERR   DD SYSOUT=*
//STDENV   DD *
_ZOS_USER_SSH_CONFIG=/etc/pas/ssh/actuarial/zos_user_ssh_config
/*
//STDPARM  DD *,SYMBOLS=JCLONLY
SH set -e; umask 077;
 P=/var/pas/xfer/actuarial; mkdir -p "$P";
 W="$P/run.$(date +%Y%m%d%H%M%S).$$";
 mkdir -m 700 "$W";
 trap 'rm -rf "$W"' EXIT;
 cp -T "//'&EXPDSN'"
 "$W/exposure_monthly.csv";
 printf '%s\n' ascii
 "put $W/exposure_monthly.csv /actuarial/data/exposure_monthly.csv"
 quit |
 sftp -b - -o BatchMode=yes -o StrictHostKeyChecking=yes
 -o UserKnownHostsFile=/etc/pas/ssh/known_hosts
 -o GlobalKnownHostsFile=/dev/null
 PASXACT@ACTUARIAL.ACME.LOCAL
/*
//*
