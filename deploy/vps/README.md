# Lowest-friction cloud deployment on a small VPS

This provider-neutral deployment runs the Telegram relay continuously and launches the read-only scanner once per minute using host cron. Any VPS provider with a Linux VM, a public IPv4 address and DNS support can be used; pricing depends on provider and region.

## 1. Prepare the VPS

- Create a small Ubuntu 24.04 VPS (start with 2 vCPU / 2 GB RAM; monitor memory and scan duration).
- Point a DNS A record such as alerts.example.com to the VPS public IPv4 address.
- Allow inbound TCP 80 and 443 in the provider firewall and host firewall.
- Install Docker Engine and the Docker Compose plugin using Docker's official Ubuntu instructions.
- Clone this repository to /opt/risk-tracker.

The DNS record must resolve before Caddy starts so it can provision a free Let's Encrypt TLS certificate.

## 2. Configure secrets

From /opt/risk-tracker/deploy/vps:

~~~bash
cp .env.example .env
nano .env
chmod 600 .env
~~~

Set:
- ALERT_DOMAIN: your DNS hostname (no scheme or path).
- ACME_EMAIL: email for certificate expiry notices.
- ALERT_API_TOKEN: generate with openssl rand -hex 32.
- TELEGRAM_BOT_TOKEN and TELEGRAM_CHAT_ID: create a bot with Telegram BotFather, send it a message, and use the target chat ID.
- MAX_SCAN_SYMBOLS: default 30, maximum 50.

Never commit .env, share the token, or put Binance exchange credentials here. The scanner uses public market endpoints only.

## 3. Start the relay and build the scanner image

~~~bash
cd /opt/risk-tracker/deploy/vps
docker compose up -d --build alerts caddy
docker compose --profile scheduled build scanner
~~~

Check the relay:

~~~bash
curl -fsS "https://$ALERT_DOMAIN/healthz"
~~~

It should return JSON with ok=true. Caddy automatically obtains and renews HTTPS certificates.

## 4. Test one scanner run

~~~bash
docker compose --profile scheduled run --rm --no-deps scanner
~~~

Inspect logs. A run with zero READY signals is normal. A market-data error or Binance 418/429 should be treated as a failed/partial scan, not as permission to relax any risk check.

## 5. Schedule every minute without overlapping runs

Install a root cron entry. flock prevents a second scan from starting while the previous one is still running:

~~~bash
sudo crontab -e
~~~

Add (adjust the repository path if different):

~~~cron
* * * * * cd /opt/risk-tracker/deploy/vps && /usr/bin/flock -n /run/lock/risk-tracker-cloud-scan.lock /usr/bin/docker compose --profile scheduled run --rm --no-deps scanner >> /var/log/risk-tracker-cloud-scanner.log 2>&1
~~~

Check the schedule and logs:

~~~bash
sudo crontab -l
sudo tail -f /var/log/risk-tracker-cloud-scanner.log
docker compose ps
~~~

The scanner is bounded to 30 high-activity candidates per run by default. It is not a full-universe scan every minute. If a scan regularly takes longer than one minute, reduce MAX_SCAN_SYMBOLS in .env and rebuild the scanner image.

## 6. Connect Android

1. Open Risk Tracker → Explore → Cloud READY alerts.
2. Enter https://YOUR_ALERT_DOMAIN as the service URL.
3. Enter the exact ALERT_API_TOKEN from .env and tap Save connection.
4. The screen fetches READY Intraday alerts and refreshes every 60 seconds while it is open.

The relay also sends Telegram notifications as soon as a fresh READY alert passes validation, even when the Android app is closed (allow Telegram notifications on Android). The app screen's list refresh is foreground-only; native FCM push is not part of this version.

## Operations and limitations

- VPS, domain registration and provider bandwidth have costs. Compare providers and choose a small instance; monitor CPU, RAM, scan duration and Binance rate-limit responses.
- The alert relay uses process-local deduplication and recent-alert history. A relay restart clears this temporary history; Telegram is best-effort and does not provide durable exactly-once delivery.
- Use a strong random bearer token and HTTPS. Rotate the token by updating .env and restarting the relay and scanner schedule.
- No exchange account API key is required. Do not add trade execution to this service.
- Signals are informational only. Recheck live price, spread, depth, funding, stop and targets before acting.
