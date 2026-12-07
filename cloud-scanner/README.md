# Risk Tracker cloud Intraday scanner

For the provider-neutral, lower-cost Linux VPS deployment with Docker Compose, automatic HTTPS, Telegram notifications and a one-minute cron schedule, start with [deploy/vps/README.md](../deploy/vps/README.md). The Cloud Run Job steps below are an alternative for users who prefer Google Cloud.

The cloud worker runs the same Kotlin Confluence V4 strategy and risk engine in `scanner-core/` that the Android app uses. It is a read-only Binance USD-M Futures scanner: it never requests trading credentials and never places or manages orders.

## What runs

- Cloud Run Job, triggered by Cloud Scheduler every minute.
- Public Binance USD-M Futures endpoints only.
- Active USDT perpetual contracts with at least USD 2,000,000 24-hour quote volume.
- A maximum of 30 candidates per minute by default, ranked by recent volatility and absolute 24-hour move. Set `MAX_SCAN_SYMBOLS` from 1 to 50 to adjust the shortlist. This bounded shortlist helps keep a run within the one-minute schedule; it is not a promise that every Binance contract is checked each minute.
- BTC H4/H1 EMA20/50/200 market regime.
- Completed H4, H1, M15 and M5 candles; fresh bid/ask, five-level depth and funding snapshots.
- Only READY Intraday plans with entry confirmation, score >=75, valid stop/targets, and all required risk/liquidity/freshness gates explicitly passing are sent to the relay.
- WATCH, DEVELOPING, AVOID, stale, incomplete or failed-gate candidates never generate notifications.
- No Scalp or Swing alerts, exchange account keys, automatic execution or position management.

The worker uses bounded concurrency and paced Binance REST calls. HTTP 418/429 or incomplete/invalid market data fail closed; it never substitutes stale values or weakens a gate. Alert IDs include the setup candle close time so repeated scheduled scans do not intentionally create a new alert for the same setup.

## Local build and tests

Requires Java 17 and Gradle 8.13. From repository root:

```bash
gradle :scanner-core:test :cloud-scanner:test :cloud-scanner:installDist --no-daemon
```

To run locally, set the relay URL and the same bearer token used by the relay:

```bash
ALERT_RELAY_URL='https://YOUR-ALERT-RELAY.run.app' \
ALERT_API_TOKEN='YOUR_SECRET' \
cloud-scanner/build/install/cloud-scanner/bin/cloud-scanner
```

## One-time cloud setup

Use a Google Cloud project with billing enabled. The cloud service choice is Google Cloud Run Jobs + Cloud Scheduler + Secret Manager; there is no database dependency.

Set your project and region:

```bash
export PROJECT_ID="YOUR_PROJECT_ID"
export REGION="YOUR_REGION"
gcloud config set project "$PROJECT_ID"
gcloud services enable run.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com cloudscheduler.googleapis.com secretmanager.googleapis.com
gcloud artifacts repositories create containers --repository-format=docker --location="$REGION"
```

### 1. Create Telegram delivery secrets

Create a Telegram bot using BotFather, open its chat and send it a message, then obtain the target chat ID. Generate one long random application token. Never commit these values or paste them into GitHub:

```bash
export ALERT_API_TOKEN="$(openssl rand -hex 32)"
printf '%s' "$ALERT_API_TOKEN" | gcloud secrets create ALERT_API_TOKEN --data-file=-
printf '%s' "YOUR_TELEGRAM_BOT_TOKEN" | gcloud secrets create TELEGRAM_BOT_TOKEN --data-file=-
printf '%s' "YOUR_TELEGRAM_CHAT_ID" | gcloud secrets create TELEGRAM_CHAT_ID --data-file=-
```

If a secret already exists, add a new version with `gcloud secrets versions add SECRET_NAME --data-file=-`.

Create service identities and grant secret access:

```bash
gcloud iam service-accounts create risk-tracker-alerts
gcloud iam service-accounts create risk-tracker-scanner
gcloud iam service-accounts create risk-tracker-scheduler

gcloud secrets add-iam-policy-binding ALERT_API_TOKEN --member="serviceAccount:risk-tracker-alerts@$PROJECT_ID.iam.gserviceaccount.com" --role="roles/secretmanager.secretAccessor"
gcloud secrets add-iam-policy-binding TELEGRAM_BOT_TOKEN --member="serviceAccount:risk-tracker-alerts@$PROJECT_ID.iam.gserviceaccount.com" --role="roles/secretmanager.secretAccessor"
gcloud secrets add-iam-policy-binding TELEGRAM_CHAT_ID --member="serviceAccount:risk-tracker-alerts@$PROJECT_ID.iam.gserviceaccount.com" --role="roles/secretmanager.secretAccessor"
gcloud secrets add-iam-policy-binding ALERT_API_TOKEN --member="serviceAccount:risk-tracker-scanner@$PROJECT_ID.iam.gserviceaccount.com" --role="roles/secretmanager.secretAccessor"
```

### 2. Deploy the alert relay

The relay sends Telegram push messages and exposes the latest in-memory READY alerts to the Android screen. It does not scan markets.

```bash
gcloud run deploy risk-tracker-alerts \
  --source cloud-alerts --region "$REGION" --allow-unauthenticated --max 1 \
  --service-account "risk-tracker-alerts@$PROJECT_ID.iam.gserviceaccount.com" \
  --set-env-vars ALERT_MAX_AGE_SECONDS=300 \
  --set-secrets ALERT_API_TOKEN=ALERT_API_TOKEN:latest,TELEGRAM_BOT_TOKEN=TELEGRAM_BOT_TOKEN:latest,TELEGRAM_CHAT_ID=TELEGRAM_CHAT_ID:latest
```

Copy the deployed HTTPS service URL:

```bash
export ALERT_RELAY_URL="$(gcloud run services describe risk-tracker-alerts --region "$REGION" --format='value(status.url)')"
```

### 3. Build and deploy the cloud scanner job

Build from the repository root so Docker can include the shared `scanner-core/` module:

```bash
export IMAGE="$REGION-docker.pkg.dev/$PROJECT_ID/containers/risk-tracker-cloud-scanner:latest"
gcloud builds submit --config cloud-scanner/cloudbuild.yaml --substitutions=_IMAGE="$IMAGE" .
```

Create the job. It receives only the relay URL and the alert-relay bearer token:

```bash
gcloud run jobs create risk-tracker-cloud-scanner \
  --image "$IMAGE" --region "$REGION" --tasks 1 --parallelism 1 \
  --max-retries 0 --task-timeout 10m \
  --service-account "risk-tracker-scanner@$PROJECT_ID.iam.gserviceaccount.com" \
  --set-env-vars "ALERT_RELAY_URL=$ALERT_RELAY_URL,MAX_SCAN_SYMBOLS=30" \
  --set-secrets "ALERT_API_TOKEN=ALERT_API_TOKEN:latest"
```

Run a one-off execution and inspect its logs before enabling the schedule:

```bash
gcloud run jobs execute risk-tracker-cloud-scanner --region "$REGION" --wait
```

### 4. Schedule every minute

Grant the scheduler identity permission to execute Cloud Run Jobs:

```bash
gcloud projects add-iam-policy-binding "$PROJECT_ID" \
  --member="serviceAccount:risk-tracker-scheduler@$PROJECT_ID.iam.gserviceaccount.com" \
  --role="roles/run.invoker"
```

Create the one-minute trigger:

```bash
gcloud scheduler jobs create http risk-tracker-cloud-scanner-every-minute \
  --location "$REGION" --schedule "* * * * *" --time-zone "UTC" \
  --uri "https://run.googleapis.com/v2/projects/$PROJECT_ID/locations/$REGION/jobs/risk-tracker-cloud-scanner:run" \
  --http-method POST \
  --oauth-service-account "risk-tracker-scheduler@$PROJECT_ID.iam.gserviceaccount.com" \
  --message-body '{}'
```

A scheduled trigger starts a job; it does not guarantee every run completes within exactly 60 seconds. Check Cloud Run execution history and logs. If runs overlap, the stable alert ID lets the single-instance relay suppress repeats after successful delivery. Monitor Binance rate limits and reduce `MAX_SCAN_SYMBOLS` if jobs regularly exceed the minute interval.

## Connect the Android app

1. Deploy the relay and copy its HTTPS URL.
2. Use the exact same `ALERT_API_TOKEN` value created in step 1.
3. In Risk Tracker, open **More → Cloud Alerts**.
4. Paste the Cloud Run relay URL and alert token, then tap **Save connection**.
5. The screen fetches READY Intraday alerts and refreshes every 60 seconds while it is open.

The relay also sends Telegram notifications, so the phone can receive READY alerts while Risk Tracker is closed (allow Telegram notifications on Android). The Android screen's polling is foreground-only; this implementation does not claim to provide native FCM push notifications.

## Operational limits and safety

- Cloud Scheduler, Cloud Run, Artifact Registry, Cloud Build and Secret Manager may incur charges; check current Google Cloud pricing and budgets before enabling the minute schedule.
- The relay intentionally has no database. Its alert list and duplicate-suppression cache are process-local and can reset after restart/scale-down. Telegram delivery is best-effort, not durable exactly-once delivery.
- The cloud worker has a 30-symbol default shortlist to fit a one-minute cadence. It does not scan the entire Binance universe each minute.
- No READY alerts in a run is a valid outcome; the worker must not lower the score or safety gates just to create alerts.
- Verify live price, order book, funding, stop and targets before considering any signal. This is informational only and not a guarantee of profitable trades.
