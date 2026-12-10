# Server watchdog

`careertrack-watchdog` checks the server every 5 minutes. When something is wrong it sends an email through SES.

## What it checks

| Check | Problem when |
| --- | --- |
| Containers | one of auth, caddy, career, gateway, notification, postgres is stopped or unhealthy |
| Health | Auth, gateway or career health does not answer 200 |
| From the internet | `PUBLIC_URL/api/auth/me` does not answer 401 |
| HTTPS certificate | it ends in less than 14 days |
| Disk | more than 85% used |
| RAM | less than 150 MiB available, or a process was killed because RAM ran out |
| Backup | the last backup failed or is older than 26 hours |
| Deploy | a deploy was rolled back (`/var/lib/careertrack-deploy/*-failed-digest`) |

## When it emails

- A problem must show up on **two runs in a row** (about 10 minutes). A container restarting during a deploy sends nothing.
- One email when a problem starts, a reminder every 6 hours while it lasts, and one email when all checks pass again.

## Settings

`/etc/careertrack-alert.env`, owned by root, mode 600:

```
ALERT_TO=<your email>
ALERT_FROM=alerts@careertrack.dev
PUBLIC_URL=https://<api host>
SMTP_HOST=...
SMTP_PORT=587
SMTP_USERNAME=...
SMTP_PASSWORD=...
```

The SMTP lines are the same SES credentials notification-service uses. The password is passed to curl in a temporary file, never on the command line.

## Commands

```bash
sudo bash -c 'set -a; . /etc/careertrack-alert.env; careertrack-watchdog --test'   # send a test email
sudo systemctl start careertrack-watchdog.service                               # run the checks now
sudo journalctl -u careertrack-watchdog.service -n 20 --no-pager                # last results
```

## Tests

From the repo root, with Docker:

```bash
docker run --rm -v "$PWD/deploy/monitoring:/w:ro" -v "$PWD/deploy/monitoring/test/stubs:/stubs:ro" ubuntu:24.04 bash /w/test/run-tests.sh
```

The tests use fake `docker`, `curl`, `systemctl` and `journalctl`, so nothing real is touched.
