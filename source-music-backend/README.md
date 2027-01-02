# Source Music cloud backup Worker

This small Cloudflare Worker stores library metadata for Source Music. It keeps tracks, playlists,
recent plays, saved searches and playlists in a JSON snapshot. Audio files stay on the tablet and
never go to this Worker.

## What it stores

- One snapshot per backup code. The app sends the code in the `X-Backup-Key` header.
- The Worker hashes the code with SHA-256 and uses the hash as the KV key. The code is not stored.
- `POST /backup` saves a version 1 snapshot. `GET /backup` returns it.
- Snapshot limit: 2 MB. Backup code: 12 to 256 characters.
- The app requires an HTTPS URL.

## Setup

1. Install Node.js 20 or later and Wrangler.
2. Create a KV namespace: `npx wrangler kv namespace create BACKUPS`.
3. Copy the namespace `id` into `wrangler.toml` in place of `REPLACE_WITH_KV_NAMESPACE_ID`.
4. Run `npx wrangler deploy`. Wrangler prints the `https://...workers.dev` URL.
5. In Source Music, open **Settings**, paste that URL into **Backup Worker URL**, and set a
   **Backup code** of 12 or more characters. Use the same URL and code on every tablet.

Do not put the backup code or Cloudflare credentials in this repository. No credentials are needed in
the app to deploy; each user picks a private backup code.

## Check

Run `node --check worker.js` to check the syntax. The Worker does not provide accounts or recovery:
if you forget the backup code, the saved snapshot cannot be read.
