# USER backend

Private API for the USER Android client.

## Routes
- GET /health — public service health.
- GET /pair?phone=<international-number> — creates a WhatsApp linked-device pairing code. Requires `X-USER-API-KEY`.
- GET /check — intentionally returns HTTP 501. WhatsApp does not provide a public username-availability API, so this backend does not fabricate availability results.

## Required environment variable
- `USER_API_KEY`: random secret, at least 32 characters. The Android client must send it as `X-USER-API-KEY`.

## Deployment
Render Web Service:
- Root Directory: `backend`
- Build Command: `npm install`
- Start Command: `npm start`
- Health Check Path: `/health`

## Important limitations
Render Free services can spin down after inactivity and have ephemeral storage. Baileys session credentials stored under the instance temporary directory can be lost on restart/redeploy. Do not use this free deployment as durable WhatsApp session hosting. For durable sessions, use persistent storage and a paid always-on instance. Never share pairing codes or session credentials.
