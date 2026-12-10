# Put PropertyHub4U online (staging, then production)

A plain step-by-step guide (ADR-012 in `docs/architecture.md`). No server experience needed: copy the commands exactly and replace everything in `<angle brackets>`. The examples use the domain **example.in**; use your own.

| Part | Where | Address |
|---|---|---|
| Website (React app) | **Cloudflare Pages** (free) | `https://example.in` and `https://www.example.in` |
| API (Spring Boot) + MySQL + photos | **Hostinger VPS KVM 1** (4 GB, Ubuntu 24.04), Docker Compose | `https://api.example.in` |
| DNS, HTTPS, protection | **Cloudflare** (free plan, records "proxied") | |
| Listing photos | **Cloudflare R2** public bucket `propertyhub-media` (free up to 10 GB) | `https://media.example.in` |
| Off-site backups | a private bucket via **rclone** (Cloudflare R2 by default) | |

On the VPS, `infra/docker-compose.prod.yml` runs `nginx` (HTTPS for `api.example.in`, forwards `/api/`; serves photos from `/media/` only in the local-storage fallback), `backend` and `mysql`. Photos go to R2 (step 7a). Neither MySQL nor the backend is reachable from the internet.

The same setup first runs as a **private staging site** (Cloudflare Access login, fixed OTP code, Razorpay test payments) and then becomes **production**.

---

## 1. Accounts you need

1. **Hostinger:** a **VPS KVM 1** with **Ubuntu 24.04** (plain OS, no panel). Note its **IP address** (VPS > Overview). It upgrades to KVM 2 in place later.
2. **Cloudflare:** a free account at cloudflare.com.
3. **GitHub:** access to the `propertyhub` repository.
4. **Razorpay:** a test-mode account (live mode after merchant approval).

## 2. Move the domain's DNS to Cloudflare

1. Cloudflare dashboard > **Add a domain** > `example.in` > Free plan.
2. Cloudflare shows two **nameservers**. At your domain registrar replace the existing nameservers with these two. **GoDaddy:** My Products → your domain → **DNS** → **Nameservers** → *Change nameservers* → *I'll use my own nameservers* → enter the two Cloudflare names → Save (turn off GoDaddy DNSSEC first if it is on). The domain stays registered and renewed at GoDaddy; only DNS moves. It takes from minutes to a day; Cloudflare emails you when the domain is active.
3. In Cloudflare > **DNS > Records** add (delete old `A`/`AAAA` records for `api`):

| Type | Name | Content | Proxy status |
|---|---|---|---|
| A | `api` | `<server-ip>` | **Proxied** (orange cloud) |

The `example.in` and `www` records are created by Cloudflare Pages in step 9.

4. **SSL/TLS > Overview:** set the encryption mode to **Full (strict)**. **SSL/TLS > Edge Certificates:** switch on **Always Use HTTPS**.
5. **SSL/TLS > Origin Server:** switch **Authenticated Origin Pulls** **on** now, before the server exists. Cloudflare then shows its client certificate to the server on every request, and the server refuses everyone else (`ssl_verify_client on` in `infra/nginx`, with Cloudflare's public CA in `infra/nginx/cloudflare/authenticated_origin_pull_ca.pem`). Order matters: AOP on in Cloudflare **first**, then start the server (step 8). The other way round, the API would answer 400 to Cloudflare until you switch AOP on. Never switch AOP off while the server runs: the API goes down (Cloudflare error 400) until it is on again. **Limit:** this zone-level AOP uses Cloudflare's shared certificate, so it proves "comes through Cloudflare", not "comes through *your* Cloudflare account"; the server additionally refuses unknown hostnames (`ssl_reject_handshake`). On staging, keep `ADMIN_PHONES` empty or to your own number and the fixed OTP secret; before staging holds real data, switch to per-hostname AOP with your own certificate (Cloudflare: SSL/TLS > Origin Server > Authenticated Origin Pulls > per-hostname) — tracked as a follow-up.

## 3. Origin certificate (HTTPS between Cloudflare and the server)

Cloudflare > **SSL/TLS > Origin Server > Create Certificate**: key type RSA, host names `api.example.in`, validity 15 years > Create. Keep the page open: you copy both boxes into the server in step 7. (The private key is shown only once; if you lose it, revoke and create a new one.)

## 4. Create an SSH key on your computer (once)

```bash
ls ~/.ssh/id_ed25519.pub || ssh-keygen -t ed25519 -C "propertyhub-server"
cat ~/.ssh/id_ed25519.pub     # copy this whole line
```

## 5. Prepare the server (once)

From the repository folder on your computer, copy the setup scripts to the server and run them:

```bash
scp infra/scripts/server-setup.sh infra/scripts/cloudflare-ips.txt root@<server-ip>:
ssh root@<server-ip>
bash server-setup.sh --cloudflare-only deploy "<paste your id_ed25519.pub line>"
```

This installs Docker, rclone, a firewall (only ports 22, 80, 443), fail2ban (blocks password guessers), automatic security updates and 2 GB swap, and creates the user `deploy`. It stops before locking SSH if the `deploy` user has no key, and checks (`sshd -T`) that password and root logins are really off. `--cloudflare-only` lets ports 80/443 accept new connections only from Cloudflare (ufw for the server, plus a `DOCKER-USER` iptables rule for Docker's published ports, which ufw does not cover; the containers' own outgoing connections to MSG91 and Razorpay are not affected). The ports are published on IPv4 only; Cloudflare reaches the server through the IPv4 `A` record. Together with Authenticated Origin Pulls nobody can reach the API around Cloudflare (or around Cloudflare Access on staging).

**Password and root logins over SSH are switched off.** Keep the root terminal open and test in a **new** terminal:

```bash
ssh deploy@<server-ip>
```

From now on always log in as `deploy`.

## 6. Get the code onto the server

Give the server read-only access to GitHub with a deploy key:

```bash
ssh-keygen -t ed25519 -N "" -f ~/.ssh/github -C "propertyhub-server"
cat ~/.ssh/github.pub
```

GitHub: repository > Settings > Deploy keys > Add deploy key, paste, leave "Allow write access" **off**. Then:

```bash
printf 'Host github.com\n  IdentityFile ~/.ssh/github\n' >> ~/.ssh/config
git clone git@github.com:deepoosandy/propertyhub.git ~/propertyhub
cd ~/propertyhub
```

All server commands below run in `~/propertyhub`.

## 7. Origin certificate on the server

```bash
nano infra/nginx/certs/origin.pem   # paste "Origin Certificate" from step 3, save (Ctrl+O, Enter, Ctrl+X)
nano infra/nginx/certs/origin.key   # paste "Private Key" from step 3, save
chmod 600 infra/nginx/certs/origin.key
```

These files are never committed (`.gitignore`).

## 7a. Photo bucket (Cloudflare R2) and storage token

The backend stores listing photos in R2 (`MEDIA_STORAGE=r2`, default) and the browser loads them from `https://media.example.in`. Each R2 token is scoped to one bucket, so a leaked backend token cannot touch the backups (and the reverse):

| Token | Permission | Bucket | Used by | Stored in |
|---|---|---|---|---|
| `media` | Object Read & Write | `propertyhub-media` only | backend uploads/deletes, `migrate-media-to-r2.sh`, `restore.sh --r2-media` | `infra/.env.prod` (`R2_*`) |
| `backups` | Object Read & Write | `propertyhub-backups` only | `backup.sh`, `restore.sh` | host rclone config of `deploy` (remote `r2-backups`), step 14 |
| `media-read` | Object Read only | `propertyhub-media` only | nightly photo backup | host rclone config (remote `r2-media-ro`), step 14 |

The backend container only receives the four `R2_*` values (`infra/docker-compose.prod.yml`); the backup tokens are never in `.env.prod`.

1. Cloudflare > **R2** > (enable R2, free tier) > **Create bucket** `propertyhub-media` (location Automatic). Also create `propertyhub-backups` now (private, used in step 14).
2. Bucket `propertyhub-media` > **Settings > Custom Domains > Connect Domain** > `media.example.in` (Cloudflare adds the DNS record and HTTPS). Leave the **r2.dev** public URL **disabled**: photos are public only through your domain, which keeps Cloudflare caching and protection. `propertyhub-backups` gets **no** public access.
3. R2 > **Manage API tokens > Create API token** named `media`: permission **Object Read & Write**, **Apply to specific buckets only**: `propertyhub-media` (only this one); no TTL or a long one you renew. It cannot create or delete buckets or touch any other bucket. Note the **Access Key ID** and **Secret Access Key** (shown once) and the **Account ID** (R2 > Overview). The two backup tokens follow in step 14.
4. In `infra/.env.prod` (step 8): `R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`, `R2_MEDIA_BUCKET=propertyhub-media`; `MEDIA_PUBLIC_BASE_URL` defaults to `https://media.<DOMAIN>/`. The backend refuses to start when one of them is missing (the log names the missing variable, never a value).
5. No CORS rule is needed: the website shows photos with `<img>`, which does not use CORS. The website's CSP allows the photo host through `VITE_MEDIA_ORIGIN` (step 9; a production Pages build fails without it).
6. Stop browsers from guessing file types on the photo host: Cloudflare > your domain > **Rules > Transform Rules > Modify Response Header > Create rule** `media nosniff`: *Custom filter expression*, field **Hostname** equals `media.example.in`; then **Set static** header `X-Content-Type-Options` = `nosniff`. Deploy. Check: `curl -sI https://media.example.in/<any key> | grep -i x-content-type` shows `nosniff`.

Uploaded keys are unique (`<year>/<month>/<id>/<variant>.jpg`), stored with `Content-Type: image/jpeg` and `Cache-Control: public, max-age=31536000, immutable`. Deleting a failed upload removes its objects.

**Fallback (no R2):** `MEDIA_STORAGE=local` and `MEDIA_PUBLIC_BASE_URL=https://api.example.in/media/`: photos are written to the `media` volume and Nginx serves them at `/media/`. Use `VITE_MEDIA_ORIGIN` empty then (the API origin is already allowed).

**Moving existing photos from the volume to R2 (one-off, e.g. a staging that started with `local`):** the database stores relative keys only, so no database change is needed.

```bash
# 1. R2 settings in .env.prod, still MEDIA_STORAGE=local; then preview and copy:
infra/scripts/migrate-media-to-r2.sh            # dry run: lists what would be copied
infra/scripts/migrate-media-to-r2.sh --apply    # copies (skips files already there), then checks every file
# 2. Switch: MEDIA_STORAGE=r2, MEDIA_PUBLIC_BASE_URL=https://media.example.in/ (or remove the line)
infra/scripts/deploy.sh --no-pull
# 3. Copy uploads made between step 1 and the restart (idempotent, never deletes):
infra/scripts/migrate-media-to-r2.sh --apply
```

Photos uploaded in that short window show as broken until step 3 runs. Keep the `media` volume until the site has run on R2 for a while; the script never deletes anything.

## 8. Server settings file `infra/.env.prod`

```bash
cp infra/.env.prod.example infra/.env.prod
chmod 600 infra/.env.prod
nano infra/.env.prod
```

Every line is explained in the file. For staging:

| Setting | Value |
|---|---|
| `DOMAIN` | `example.in` |
| `API_DOMAIN` | `api.example.in` |
| `SPRING_PROFILES_ACTIVE` | `staging` |
| `MYSQL_PASSWORD`, `MYSQL_ROOT_PASSWORD`, `JWT_SECRET` | each a new random value: run `openssl rand -base64 48` three times |
| `ADMIN_PHONES` | your phone, e.g. `+919876543210` (becomes admin on first login) |
| `OTP_DEV_CODE` | a 6-digit code testers type instead of an SMS code, e.g. `482913` |
| `MSG91_*` | leave empty for now (staging then skips SMS) |
| `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` | Razorpay Dashboard in **Test mode** > Account & Settings > API Keys (`rzp_test_...`) |
| `RAZORPAY_WEBHOOK_SECRET` | any random value; you enter the same in step 12 |
| `R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`, `R2_MEDIA_BUCKET` | from step 7a (`MEDIA_STORAGE=r2`; `MEDIA_PUBLIC_BASE_URL` empty = `https://media.<DOMAIN>/`) |
| `BACKUP_REMOTE`, `MEDIA_BACKUP_SOURCE` | after step 14: `r2-backups:propertyhub-backups`, `r2-media-ro:propertyhub-media` |

**Never** commit or share this file. Then start the API:

```bash
infra/scripts/deploy.sh --no-pull     # 5–10 minutes the first time
```

It ends with `Deploy of <commit> OK`: it has tested the API inside the server and checked that the origin refuses requests without Cloudflare's client certificate. Check from your computer: `https://api.example.in/api/v1/cities` shows the cities (before you switch on Cloudflare Access in step 10). Opening `https://<server-ip>` directly must fail.

## 9. Website on Cloudflare Pages

Cloudflare > **Workers & Pages > Create > Pages > Connect to Git** > choose the repository, then:

| Setting | Value |
|---|---|
| Production branch | `main` |
| Framework preset | None |
| Root directory | `frontend` |
| Build command | `npm run build` |
| Build output directory | `dist` |
| Environment variables (Production **and** Preview) | `VITE_API_BASE_URL` = `https://api.example.in/api/v1`, `VITE_MEDIA_ORIGIN` = `https://media.example.in`, `NODE_VERSION` = `22` |

Save and deploy. Then **Custom domains > Set up a domain**: add `example.in` and `www.example.in` (Cloudflare creates the DNS records).

What the build includes: `frontend/public/_redirects` sends every page address to the app (client-side routes), and `frontend/public/_headers` sets the security headers (CSP allowing Razorpay Checkout, the API origin and the photo host, which the build fills in from `VITE_API_BASE_URL` and `VITE_MEDIA_ORIGIN`; HSTS; one-year cache for `/assets/*`). No mock code is in the build. Every push to `main` redeploys the website automatically; the API is updated separately (step 15).

Note: login only works on `example.in` / `www.example.in`. Preview addresses (`*.pages.dev`) are a different site, so the API's login cookie and CORS refuse them.

## 10. Keep staging private: Cloudflare Access

Cloudflare > **Zero Trust** (free plan, up to 50 users; choose a team name) > **Access > Applications**:

1. **Add an application > Self-hosted**, name `PropertyHub staging`, add **three** public host names: `example.in`, `www.example.in`, `api.example.in`. Session duration 24 h.
   - Policy: **Allow**, Include > Emails > the testers' email addresses (they log in with a one-time code sent by email).
   - Advanced settings > **CORS**: switch on **Bypass OPTIONS requests to origin** (the API answers the browser's CORS checks itself).
   - Cookie settings: SameSite **Lax**.
2. **Add an application > Self-hosted**, name `Razorpay webhook`, host `api.example.in`, path `api/v1/payments/webhook`. Policy: action **Bypass**, Include > Everyone. Razorpay's servers cannot log in; the webhook checks Razorpay's signature itself. (A more specific path wins over the application in 1.)
3. Optional, for uptime monitoring during staging: a third **Bypass** application for `api.example.in` path `api/v1/cities`.

Testers: open `https://example.in`, log in with their email code, then **open `https://api.example.in/api/v1/cities` once** in the same browser (it signs them in to the API host; afterwards the app's requests pass). This is why Access is used instead of a site password: a password prompt would collide with the app's own login token on the API.

## 11. Test logins

Open `https://example.in`, enter any phone number, then the `OTP_DEV_CODE` (no SMS is sent while `MSG91_AUTH_KEY` is empty). Your `ADMIN_PHONES` number gets the admin area. Post a listing with photos and check they show.

## 12. Test payments (Razorpay test mode)

Razorpay Dashboard (Test mode) > **Webhooks > Add**: URL `https://api.example.in/api/v1/payments/webhook/razorpay`, secret = `RAZORPAY_WEBHOOK_SECRET`, events `payment.captured` and `payment.failed`. Buy a plan on the site and pay with Razorpay's test card or test UPI id (Razorpay docs, "Test card details"). No real money moves.

## 13. Switch to production (checklist)

1. [ ] **MSG91 + DLT:** register the sender id and SMS templates on the DLT portal (TRAI rule in India), create the matching flow templates in MSG91, set `MSG91_AUTH_KEY`, `MSG91_OTP_TEMPLATE_ID`, `MSG91_OTP_VARIABLE` and the `MSG91_TEMPLATE_*` ids. Test once on staging: a real SMS code must arrive.
2. [ ] **Razorpay live:** after merchant approval, switch the Dashboard to Live mode, create live API keys and a live webhook `https://api.example.in/api/v1/payments/webhook/razorpay` (events `payment.captured`, `payment.failed`) with a **new** secret. Put `rzp_live_...`, the key secret and the new webhook secret into `.env.prod`.
3. [ ] `OTP_DEV_CODE=` (empty). Production refuses to start if it is set.
4. [ ] `SPRING_PROFILES_ACTIVE=prod`.
5. [ ] Test data: to start with an empty database, back up (`infra/scripts/backup.sh`), then `docker compose -f infra/docker-compose.prod.yml --env-file infra/.env.prod down` and `docker volume rm propertyhub_mysql-data propertyhub_media` (this **deletes** all staging data). Also empty the photo bucket: Cloudflare > R2 > `propertyhub-media` > select all objects > Delete (staging photos would otherwise stay public under their old addresses).
6. [ ] `infra/scripts/deploy.sh --no-pull`. Production refuses to start without the MSG91 and Razorpay keys; if the backend stays unhealthy, `deploy.sh` prints the reason.
7. [ ] Cloudflare Zero Trust > Access > Applications: **delete** `PropertyHub staging` (and the optional bypass apps). The site is now public.
8. [ ] Log in with a real SMS code, make one small real payment and refund it in the Razorpay Dashboard.
9. [ ] Backups (step 14) and monitoring (step 16) are set up.

## 14. Backups

`infra/scripts/backup.sh` writes a database dump and a photo archive to `/var/backups/propertyhub` (kept **14 days**), then copies both to `BACKUP_REMOTE` with rclone (kept **30 days**). `deploy.sh` also runs it before every deploy. The photo archive holds only the local `media` volume (fallback or not yet migrated); the photos in R2 are mirrored by `infra/scripts/backup-media-bucket.sh` (called by `backup.sh`) from `MEDIA_BACKUP_SOURCE` into `BACKUP_REMOTE/media/current/`. A photo deleted or replaced in the media bucket is moved to `BACKUP_REMOTE/media/removed/<date>/` and kept **30 days**, so a deletion never wipes the backup at once; if the media bucket lists no files while the backup has some (wrong bucket or token), the mirror stops with an error instead of emptying the backup.

**Off-site bucket (Cloudflare R2, free up to 10 GB):** bucket `propertyhub-backups` (private, created in step 7a). R2 > **Manage API tokens > Create API token** twice:

- `backups`: **Object Read & Write**, specific bucket `propertyhub-backups` only.
- `media-read`: **Object Read only**, specific bucket `propertyhub-media` only.

On the server, as `deploy` (the keys go into `~/.config/rclone/rclone.conf`, readable only by `deploy`; never into `.env.prod`, so the backend container never sees them):

```bash
rclone config create r2-backups s3 provider=Cloudflare access_key_id=<backups-key-id> secret_access_key=<backups-secret> endpoint=https://<account-id>.r2.cloudflarestorage.com acl=private no_check_bucket=true
rclone config create r2-media-ro s3 provider=Cloudflare access_key_id=<media-read-key-id> secret_access_key=<media-read-secret> endpoint=https://<account-id>.r2.cloudflarestorage.com no_check_bucket=true
chmod 600 ~/.config/rclone/rclone.conf
rclone lsf r2-backups:propertyhub-backups     # works (empty at first)
rclone lsf r2-media-ro:propertyhub-media      # lists the photo folders (empty before the first upload)
```

Set `BACKUP_REMOTE=r2-backups:propertyhub-backups` and `MEDIA_BACKUP_SOURCE=r2-media-ro:propertyhub-media` in `.env.prod` (remote names only, no secrets). Any other rclone provider (Backblaze B2, S3, Google Drive, …) works the same way for `BACKUP_REMOTE` with its own `rclone config`.

Nightly run (as `deploy`):

```bash
crontab -e
# add this line, save:
30 2 * * * /home/deploy/propertyhub/infra/scripts/backup.sh >> /var/backups/propertyhub/backup.log 2>&1
```

Check the next morning: `tail /var/backups/propertyhub/backup.log` ends with `Photo bucket backup done` (or `... not backed up` if `MEDIA_BACKUP_SOURCE` is empty).

**Restore** (replaces all current data, asks you to type RESTORE, makes a safety backup first):

```bash
infra/scripts/restore.sh --list                                   # backups in the bucket
infra/scripts/restore.sh db-<date>.sql.gz media-<date>.tar.gz     # fetched from the bucket if not on the server
infra/scripts/restore.sh --r2-media            # photos in R2: dry run (what would be copied back)
infra/scripts/restore.sh --r2-media --apply    # copies BACKUP_REMOTE/media/current into the media bucket (never deletes)
```

`--r2-media` writes with the backend's `media` token from `.env.prod` and reads the backup with the host's `r2-backups` remote. Photos deleted in the last 30 days are under `media/removed/<date>/` in the backup bucket; copy single ones back with `rclone copy`.

Practise a restore once per milestone (ADR-012), e.g. on staging.

## 15. Updating the API

After new code is merged into `main` (the website updates itself on Cloudflare Pages):

```bash
ssh deploy@<server-ip>
cd ~/propertyhub
infra/scripts/deploy.sh
```

It pulls the code, builds the new backend image while the old one keeps running, backs up, restarts, waits for the backend (database migrations run automatically) and tests the API. If anything fails it prints how to go back to the previous version.

Server upkeep: security updates install automatically. Once a month: `sudo apt update && sudo apt upgrade -y`, then `sudo reboot` if it says a restart is required (everything comes back by itself). A few times a year, **on your computer** (not the server): `infra/scripts/update-cloudflare-ips.sh`, commit the two changed files and merge to `main`; then `infra/scripts/deploy.sh` on the server recreates Nginx and updates the firewall list. Nginx config changes are always tested (`nginx -t`) before the running Nginx is replaced. Cloudflare's origin-pull CA in `infra/nginx/cloudflare/` expires in November 2029; replace it from the source URL in the file before then.

## 16. Uptime monitoring (free)

At [uptimerobot.com](https://uptimerobot.com) add an **HTTPS monitor** for `https://api.example.in/api/v1/cities` and one for `https://example.in`, every 5 minutes, with email alerts. During staging the website monitor sees the Access login page (still "up"); the API monitor needs the bypass from step 10.3.

## 17. Troubleshooting

| Problem | What to do |
|---|---|
| What is running | `docker compose -f infra/docker-compose.prod.yml --env-file infra/.env.prod ps` |
| Backend logs | `... logs --tail 200 backend` (same prefix as above) |
| Backend "unhealthy" after deploy | Read the log: usually a missing setting (`must be set`), `OTP_DEV_CODE must be empty in prod`, or a database migration error. Fix, then `infra/scripts/deploy.sh --no-pull` |
| Cloudflare error 526 | Origin certificate missing or wrong: redo steps 3 and 7, then `docker compose ... up -d --force-recreate nginx` |
| Cloudflare error 400 "No required SSL certificate" | Authenticated Origin Pulls is off in Cloudflare: switch it on (step 2.5) |
| Cloudflare error 521/522 | Nginx not running or the firewall blocks Cloudflare: `docker compose ... ps`, `sudo systemctl status propertyhub-cloudflare-firewall` |
| `502 Bad Gateway` | The backend is (re)starting or down: check its logs |
| Website loads but every request fails (CORS) | `VITE_API_BASE_URL` in Pages must be `https://api.<domain>/api/v1`; redeploy Pages after changing it. On staging open the API address once (step 10) |
| Logged out after reload | You are on a `*.pages.dev` address: use `example.in` |
| `413` when uploading a photo | The photo is over 10 MB |
| Backend log `app.media.storage=r2 needs these environment variables` | Fill in the named `R2_*` settings (step 7a), then `deploy.sh --no-pull` |
| Photos upload but show broken | `https://media.example.in/<key>` must open: custom domain connected (step 7a.2), `MEDIA_PUBLIC_BASE_URL` = that host; blocked by the CSP: set `VITE_MEDIA_ORIGIN` in Pages and redeploy |
| Upload fails with 500, log mentions S3/R2 `403` | The `media` token lacks Object Read & Write on `propertyhub-media`, or `R2_MEDIA_BUCKET` is wrong |
| Backup log: `lists no files but the backup has some: not syncing` | `MEDIA_BACKUP_SOURCE` points at the wrong bucket or the `media-read` token cannot list it: `rclone lsf r2-media-ro:propertyhub-media` |
| `429 Too Many Requests` on login | Too many OTP attempts from one network: wait a few minutes |
| Backup log: rclone error | As `deploy`, `rclone lsf r2-backups:propertyhub-backups` and `rclone lsf r2-media-ro:propertyhub-media` must work; check the `backups`/`media-read` tokens, `BACKUP_REMOTE` and `MEDIA_BACKUP_SOURCE` |
| Disk full | `df -h`; old images: `docker image prune -f`; old backups are removed after 14 days |
| Out of memory | `free -h`; upgrade to KVM 2 in the Hostinger panel (no reinstall needed) |
| Locked out of SSH | Hostinger panel > VPS > Browser terminal |
