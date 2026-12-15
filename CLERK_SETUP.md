# Google sign-in with Clerk

Existing KDEX email/password authentication is unchanged. Google sign-in exchanges a short-lived Clerk session token for the normal KDEX session. First sign-in creates a standard trader account and wallet. A matching existing email is **not** automatically linked to a wallet.

1. In a Clerk development instance, enable the Google social connection. For production, follow Clerk's Google custom credentials setup. Keep Google as the only sign-in strategy on this Clerk instance if Google-only Clerk access is required.
2. Configure the backend process (not the browser):
   - `CLERK_ENABLED=true`
   - `CLERK_ISSUER`: your HTTPS Frontend API origin, without a path.
   - `CLERK_JWKS_URL`: optional; defaults to `CLERK_ISSUER` followed by `/.well-known/jwks.json`. If set, use the HTTPS JWKS URL on the same Clerk Frontend API origin.
   - `CLERK_SECRET_KEY`: the corresponding Clerk backend secret. Never commit it.
   - `CLERK_AUTHORIZED_PARTIES`: comma-separated exact frontend origins, e.g. `http://localhost:3000,https://kdex.krisharma.xyz`. These are the origins where the browser starts Clerk sessions, not the backend origin.
3. Configure the frontend build with `NEXT_PUBLIC_CLERK_PUBLISHABLE_KEY` for that same instance. Without a key, no Google button is rendered. If frontend and backend origins differ, the current backend CORS origin allowlist must also include the frontend.
4. Allow the frontend's redirect destinations in Clerk (the app uses `/oauth/callback` and `/oauth/complete`). Run a real sign-in in an isolated development instance; check that a second sign-in returns the same wallet and that an existing password account still signs in.

Clerk defaults to enabled and requires a valid issuer, secret, and authorized origins at startup. Set `CLERK_ENABLED=false` to start an environment without Clerk credentials or to disable the endpoint. Flyway adds only the dedicated identity table; existing user and wallet rows are untouched.
