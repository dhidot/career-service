#!/bin/bash
# Tests for careertrack-watchdog with fake docker, curl, systemctl and journalctl.
# Run from the repo root (needs Docker):
#   docker run --rm -v "$PWD/deploy/monitoring:/w:ro" -v "$PWD/deploy/monitoring/test/stubs:/stubs:ro" ubuntu:24.04 bash /w/test/run-tests.sh
set -u
export PATH=/stubs:$PATH WATCHDOG_STATE=/state DEPLOY_STATE=/deploy
export ALERT_TO=me@example.com ALERT_FROM=alerts@example.com SMTP_HOST=smtp.example.com SMTP_USERNAME=user SMTP_PASSWORD=secret-pass
mkdir -p /fake/http /fake/containers /deploy /state
W=/w/careertrack-watchdog
mails() { grep -c '^Subject:' /fake/mails 2>/dev/null || echo 0; }
pass=0; fail=0
check() { if [ "$2" = "$3" ]; then echo "PASS $1"; pass=$((pass+1)); else echo "FAIL $1: got [$2] want [$3]"; fail=$((fail+1)); fi; }

out="$($W)"; check "all fine" "$out" "watchdog: ok"; check "no mail when fine" "$(mails)" 0

echo 000 > /fake/http/http___127_0_0_1_18080_actuator_health
$W > /dev/null; check "one bad run sends nothing" "$(mails)" 0
$W > /dev/null; check "second bad run sends alert" "$(mails)" 1
grep -q "Gateway health menjawab 000" /fake/mails; check "alert names the problem" $? 0
$W > /dev/null; check "same problem, no repeat yet" "$(mails)" 1

echo "exited " > /fake/containers/notification
$W > /dev/null; check "new problem seen once: no mail" "$(mails)" 1
$W > /dev/null; check "new problem confirmed: mail" "$(mails)" 2
grep -q "Subject: \[CareerTrack\] 2 masalah" /fake/mails; check "count in subject" $? 0

# Reminder after REMIND_HOURS
echo $(( $(date +%s) - 7*3600 )) > /state/last-mail
$W > /dev/null; check "reminder after 6 hours" "$(mails)" 3

rm /fake/http/http___127_0_0_1_18080_actuator_health /fake/containers/notification
$W > /dev/null; check "recovery mail" "$(mails)" 4
grep -q "Subject: \[CareerTrack\] Server normal lagi" /fake/mails; check "recovery subject" $? 0
$W > /dev/null; check "quiet after recovery" "$(mails)" 4

# Numbers that change between runs still count as the same problem.
MEM_MIN_MIB=999999 $W > /dev/null; MEM_MIN_MIB=999999 $W > /dev/null
check "changing RAM numbers still alert" "$(mails)" 5
rm -f /state/*

: > /fake/mails
echo exit-code > /fake/backup-result; $W >/dev/null; $W >/dev/null
grep -q "Backup database terakhir gagal" /fake/mails; check "failed backup" $? 0
rm /fake/backup-result; rm -f /state/*; : > /fake/mails
date -d "-30 hours" "+%a %Y-%m-%d %H:%M:%S UTC" > /fake/backup-ts; $W >/dev/null; $W >/dev/null
grep -q "lebih dari 26 jam" /fake/mails; check "old backup" $? 0
rm /fake/backup-ts; rm -f /state/*; : > /fake/mails

echo sha256:abc > /deploy/career-failed-digest; $W >/dev/null; $W >/dev/null
grep -q "Deploy career gagal" /fake/mails; check "failed deploy" $? 0
rm /deploy/career-failed-digest; rm -f /state/*; : > /fake/mails

echo "Out of memory: Killed process 123 (java)" > /fake/kernel; $W >/dev/null; $W >/dev/null
grep -q "OOM" /fake/mails; check "OOM kill" $? 0
rm /fake/kernel; rm -f /state/*; : > /fake/mails

out="$($W --test)"; check "test mail" "$out" "Test email sent."
grep -q "PASSWORD ON COMMAND LINE" /fake/mails; check "password never on command line" $? 1
grep -q "netrc-perm=600" /fake/mails; check "netrc file is private" $? 0

unset SMTP_PASSWORD; rm -f /state/*
echo 000 > /fake/http/http___127_0_0_1_18083_actuator_health_readiness
$W >/dev/null 2>&1; $W >/dev/null 2>/tmp/err
grep -q "email settings missing" /tmp/err; check "missing settings is logged" $? 0
check "no reported state without mail" "$(cat /state/reported 2>/dev/null)" ""
echo "passed=$pass failed=$fail"
[ "$fail" -eq 0 ]
