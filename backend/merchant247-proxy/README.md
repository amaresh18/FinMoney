# FinMoney Merchant247 Static-IP Proxy & Webhook Receiver

Merchant247 requires:
1. **Static Whitelisted IPs** (up to 3 IPv4/IPv6 addresses) for all `/api/v1/external/*` calls.
2. **HTTPS Webhook URLs** (returning HTTP `2xx`) for `transaction.status` callbacks from Merchant247's outbound IP **`13.204.248.112`**.
3. **Server-side credential protection** so `MERCHANT247_CLIENT_SECRET` is never embedded in the Android APK.

## 1. Deploy with a Static Outbound IP
- **Option A (Google Cloud Run + Cloud NAT)**: Deploy this container on Cloud Run, attach a Serverless VPC Access connector routed through Cloud NAT with a reserved static IPv4 address.
- **Option B (VPS / EC2 / Lightsail / DigitalOcean)**: Run behind Nginx/Caddy with HTTPS (`Let's Encrypt`) on a server with a static public IPv4 address.

## 2. Configure Environment Variables on Server
Copy `.env.example` to `.env` and fill in:
- `MERCHANT247_CLIENT_ID`
- `MERCHANT247_CLIENT_SECRET`
- `MERCHANT247_UPSTREAM_BASE_URL=https://live.merchant247.in/api/v1/external`
- `PROXY_SHARED_SECRET=<long-random-secret>`
- `ENFORCE_WEBHOOK_IP=true`

## 3. Configure Merchant247 Dashboard (`dashboard.merchant247.in`)
- **Developer Settings → Whitelisted IPs**: Add your server's **static public IPv4** (e.g., your Cloud NAT IP or VPS IP).
- **Developer Settings → Webhooks**: Add `https://<your-proxy-domain>/webhooks/merchant247`.
- **Your Server Firewall**: Allow inbound HTTPS from Merchant247 webhook source IP **`13.204.248.112`**.

## 4. Connect FinMoney Android App (AI Studio Secrets Panel)
Set:
- `MERCHANT247_BASE_URL=https://<your-proxy-domain>/api/v1/external/`
- `MERCHANT247_PROXY_TOKEN=<same-value-as-PROXY_SHARED_SECRET>`
