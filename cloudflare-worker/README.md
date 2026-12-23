# MIRA AI API — Cloudflare Worker

This Worker keeps the Google Gemini API key off the Android device and provides a free-tier-only text model router.

## Models

The initial allowlist contains only these standard text-generation models documented with free-tier input/output pricing:

- `gemini-3.8-flash`
- `gemini-3.5-flash-lite`

This is deliberately **not** a list of ten aliases. Do not add a model unless its standard text generation is confirmed free for the Google AI Studio project being used. Model availability and quotas can change.

The router tries the first model, then falls back to the next only for HTTP 404, 429, or 503 responses. Authentication, project eligibility, and malformed-request errors are returned instead of being hidden by repeated retries. It never deliberately routes to a paid model.

## Deploy from VS Code / PowerShell

From the repository root:

```powershell
cd F:\MIRA\cloudflare-worker
npm install --save-dev wrangler
npx wrangler login
npx wrangler secret put GEMINI_API_KEY
npx wrangler deploy
```

When prompted by `wrangler secret put`, paste the Google AI Studio API key. Do not commit the key to GitHub or put it in the Android app.

After deployment, test:

```
https://YOUR-WORKER-SUBDOMAIN.workers.dev/health
```

The health endpoint reports the configured model allowlist. It does not verify that the Google project is eligible for free-tier use.

## Chat request

```json
{
  "messages": [
    { "role": "user", "content": "Hello, MIRA." }
  ]
}
```

POST to `/chat`. Successful response:

```json
{
  "reply": "Hello! How can I help?",
  "model": "gemini-3.8-flash",
  "fallbackUsed": false
}
```

## Important zero-budget notes

- Keep the Google AI Studio project on its Free tier and do not enable paid billing.
- Cloudflare Workers Free has usage limits; check the current limits for your account.
- Free model quotas are still finite. Fallback can use a different model's remaining quota, but cannot create unlimited capacity.
- Do not expose this personal endpoint publicly as an unrestricted proxy. Before sharing MIRA with other users, add an appropriate authentication and abuse-prevention design.
- Google documents that free-tier content may be used to improve its products. Avoid sending passwords or highly sensitive personal information.
