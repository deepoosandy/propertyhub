# Put PropertyHub4U online (staging, then production)

A plain step-by-step guide (ADR-012 in `docs/architecture.md`). No server experience needed: copy the commands exactly and replace everything in `<angle brackets>`. The examples use the domain **example.in**; use your own.

| Part | Where | Address |
|---|---|---|
| Website (React app) | **Cloudflare Pages** (free) | `https://example.in` and `https://www.example.in` |
| API (Spring Boot) + MySQL + listing photos | **Hostinger VPS KVM 1** (4 GB, 50 GB disk, Ubuntu 24.04), Docker Compose | `https://api.example.in` (photos under `/media/`) |
| DNS, HTTPS, protection | **Cloudflare** (free plan, records "proxied") | |
| Off-site backups | **Google Drive** (free 15 GB), encrypted by **rclone crypt** | folder `PropertyHub-backups` |

On the VPS, `infra/docker-compose.prod.yml` runs `nginx` (HTTPS for `api.example.in`, forwards `/api/`, serves the listing photos from the server disk at `/media/`), `backend` and `mysql`. Neither MySQL nor the backend is reachable from the internet.

No service in this guide needs a payment card (ADR-012, 2026-12-11). Photos can move to Cloudflare R2 later (section 18, needs a card).

The same setup first runs as a **private staging site** (Cloudflare Access login, fixed OTP code, Razorpay test payments) and then becomes **production**.

---

## 1. Accounts you need

1. **Hostinger:** a **VPS KVM 1** with **Ubuntu 24.04** (plain OS, no panel). Note its **IP address** (VPS > Overview). It upgrades to KVM 2 in place later.
   **Buying it (checkout choices):** plan **KVM 1** (1 vCPU, 4 GB RAM, 50 GB NVMe), term **24 months** (the offer price holds for the whole term; prices are shown without 18% GST) · data center **India** (closest to Lucknow/Balrampur users) · operating system **Ubuntu 24.04, plain** (no control panel, no "AI-managed", no app template) · a strong **root password** stored in your password manager (SSH keys replace it in step 5) · skip extras (free domain, business email, AI credits, website builder) · pay by UPI/RuPay/netbanking (no credit card needed). Hostinger's free weekly backups are an extra safety net on top of the nightly encrypted backups (step 14). Upgrade to KVM 2 later from Hostinger (same server and IP) when the disk warning or memory says so.
2. **Cloudflare:** a free account at cloudflare.com.
3. **GitHub:** access to the `propertyhub` repository.
4. **Razorpay:** a test-mode account (live mode after merchant approval).
5. **Google account** for the encrypted off-site backups (free 15 GB Drive; best a separate account only for backups). No payment card is needed anywhere.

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
| `MEDIA_STORAGE` | `local` (photos on the server disk; `MEDIA_PUBLIC_BASE_URL` empty = `https://<API_DOMAIN>/media/`) |
| `BACKUP_REMOTE`, `BACKUP_RCLONE_FLAGS` | keep `gdrive-crypt:` and `--drive-use-trash=false`; works after step 14 (until then the nightly backup stays on the server) |
| `DISK_WARN_PERCENT`, `BACKUP_KEEP_DAYS`, `BACKUP_REMOTE_KEEP_DAYS`, `BACKUP_MEDIA_KEEP_DAYS` | keep `80`, `14`, `30`, `2` (see step 14, Space) |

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
| Environment variables (Production **and** Preview) | `VITE_API_BASE_URL` = `https://api.example.in/api/v1`, `VITE_MEDIA_ORIGIN` = `https://api.example.in` (the photo host; a production build fails without it), `NODE_VERSION` = `22` |

Save and deploy. Then **Custom domains > Set up a domain**: add `example.in` and `www.example.in` (Cloudflare creates the DNS records).

What the build includes: `frontend/public/_redirects` sends every page address to the app (client-side routes), and `frontend/public/_headers` sets the security headers (CSP allowing Razorpay Checkout, the API origin and the photo host, which the build fills in from `VITE_API_BASE_URL` and `VITE_MEDIA_ORIGIN` (same host: listed once); HSTS; one-year cache for `/assets/*`). No mock code is in the build. Every push to `main` redeploys the website automatically; the API is updated separately (step 15).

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
5. [ ] Test data: to start with an empty database, back up (`infra/scripts/backup.sh`), then `docker compose -f infra/docker-compose.prod.yml --env-file infra/.env.prod down` and `docker volume rm propertyhub_mysql-data propertyhub_media` (this **deletes** all staging data).
6. [ ] `infra/scripts/deploy.sh --no-pull`. Production refuses to start without the MSG91 and Razorpay keys; if the backend stays unhealthy, `deploy.sh` prints the reason.
7. [ ] Cloudflare Zero Trust > Access > Applications: **delete** `PropertyHub staging` (and the optional bypass apps). The site is now public.
8. [ ] Log in with a real SMS code, make one small real payment and refund it in the Razorpay Dashboard.
9. [ ] Backups (step 14) and monitoring (step 16) are set up.

## 14. Backups (encrypted, to Google Drive)

Every night `infra/scripts/backup.sh` (also run by `deploy.sh` before every deploy):

| What | On the server (`/var/backups/propertyhub`) | On Drive (`BACKUP_REMOTE`, encrypted) |
|---|---|---|
| Database `db-<date>.sql.gz` (`mysqldump`, gzip, small) | `BACKUP_KEEP_DAYS`, **14 days** | `BACKUP_REMOTE_KEEP_DAYS`, **30 days** |
| Photos | full archive `media-<date>.tar.gz`, **2 nights** (`BACKUP_MEDIA_KEEP_DAYS`, quick local rollback) | **incremental mirror** `media/current/` (only new photos are uploaded, each photo stored once) |
| Photos deleted or replaced on the server | | moved to `media/removed/<date>/`, kept **30 days** |

Old copies on Drive are deleted for good (`--drive-use-trash=false`, so the Drive trash does not fill up). Safety stops: if the server's photo folder looks empty while the backup has photos, or more than `MEDIA_BACKUP_MAX_DELETE` (200) photos would be removed at once, the photo mirror stops with an error (rclone may already have moved up to that many photos into `media/removed/<date>/` before stopping; they stay recoverable there) (after an intended big clean-up: `MEDIA_BACKUP_MAX_DELETE=1000 infra/scripts/backup.sh` once). The photo mirror runs rclone in a short-lived container (image `rclone/rclone`) as the `deploy` user, reading the photo volume read-only. The live database always stays on the server; Drive only holds encrypted copies.

**What Drive sees:** only the folder `PropertyHub-backups` with scrambled file names and encrypted contents (rclone **crypt**). Without your crypt password and salt nobody (also not Google, also not you) can read them.

### 14.1 Google Drive access for the server (once)

Use a Google account you control (best: a separate one only for backups). The server has no browser, so the login happens on your Mac (`brew install rclone` there first).

1. On the server, as `deploy`: `rclone config` > `n` (new remote) > name **`gdrive`** > storage **`drive`** > client_id and client_secret: Enter (empty) > scope: **`drive.file`** (rclone sees only the files it created itself, nothing else in your Drive) > root_folder_id, service_account_file: Enter > advanced config: `n` > "Use web browser to automatically authenticate?": **`n`**.
2. rclone now prints a line like `rclone authorize "drive" "eyJzY29wZSI6ImRyaXZlLmZpbGUifQ"` (the code carries the `drive.file` scope). Run **exactly that line** on the Mac; a browser opens, log in with the backup account, allow. The Mac terminal prints a token (`{"access_token":...}`): copy all of it.
3. Paste it into the server prompt (`config_token>`), then shared drive: `n`, keep: `y`, quit: `q`. Then:

   ```bash
   rclone config update gdrive use_trash false     # deleted old backups do not go to the Drive trash
   rclone mkdir gdrive:PropertyHub-backups
   rclone lsd gdrive:                              # shows PropertyHub-backups
   ```

### 14.2 Encryption: the crypt remote (once)

> **WARNING: write down the password and the salt and keep them OFF the server** (password manager **and** a paper copy in a safe place). If the server is lost and you do not have them, **every backup is unreadable forever**. Never send them by chat or e-mail, never commit them.

1. Make two random values and save both in your password manager (and on paper):

   ```bash
   openssl rand -base64 32     # password
   openssl rand -base64 32     # salt
   ```
2. Create the remote **interactively** (the values are typed at hidden prompts, so they never land in the shell history or the process list): `rclone config` > `n` > name **`gdrive-crypt`** > storage **`crypt`** > remote **`gdrive:PropertyHub-backups`** > filename_encryption **`standard`** > directory_name_encryption **`true`** > password: **`y`** (type in my own), paste the password twice > password2 (salt): **`y`**, paste the salt twice > advanced config `n` > keep `y` > `q`.
3. Check:

   ```bash
   chmod 600 ~/.config/rclone/rclone.conf
   rclone lsf gdrive-crypt:                # empty, no error
   ```

`rclone.conf` keeps the password only *obscured* (reversible), so anyone with the `deploy` login can read the backups: protect the server login (step 5). The encryption protects against a leaked Google account.

In `.env.prod` keep `BACKUP_REMOTE=gdrive-crypt:` and `BACKUP_RCLONE_FLAGS=--drive-use-trash=false`. Test now: `infra/scripts/backup.sh`, then `rclone lsf gdrive-crypt:` shows the `db-<date>.sql.gz` dump(s) and the folder `media/`, `rclone lsf -R gdrive-crypt:media/current | head` shows photo files (empty until the first upload), and `rclone lsf gdrive:PropertyHub-backups` only scrambled names.

### 14.3 Nightly run and checks

As `deploy`:

```bash
crontab -e
# add this line, save:
30 2 * * * /home/deploy/propertyhub/infra/scripts/backup.sh >> /var/backups/propertyhub/backup.log 2>&1
```

Check the next morning: `tail /var/backups/propertyhub/backup.log` shows `Photo backup done` and no `WARNING`.

**Space.** Drive holds the photos **once** plus 30 small dumps plus the photos deleted in the last 30 days: roughly photos + 30 × dump. Example: 5 GB of photos and a 20 MB dump ≈ 5.6 GB of the free 15 GB. The server holds the live photos, the database, 14 dumps and **2 full photo archives** (≈ 3 × photos in total) plus Docker images (~5 GB): on the KVM 1 disk (50 GB) that is fine up to roughly 10 GB of photos; then lower `BACKUP_MEDIA_KEEP_DAYS` to 1 or 0 (no local archive; the Drive mirror still has every photo), upgrade to KVM 2 (100 GB), or move photos to R2 (section 18). Check monthly: `rclone about gdrive:` (Drive) and `df -h` (server). `backup.sh` logs `WARNING: disk of ... is NN% full` and `DISK_WARNING=1` and exits with code **3** when the backup folder's or Docker's disk is fuller than `DISK_WARN_PERCENT` (default 80). The backup itself is complete then; `deploy.sh` and `restore.sh` continue. Free space: `docker image prune -f`, lower the keep days, or upgrade.

**Revoke access** (lost server, changed plan): Google account > **Security > Your connections to third-party apps & services > rclone > Delete all connections**. The server can then no longer write to Drive; the files stay in your Drive. Create a new token with 14.1 later.

### 14.4 Restore on the server

Replaces all current data, asks you to type RESTORE, makes a safety backup first (database + local photo archive; it does not touch the Drive photo mirror being restored):

```bash
infra/scripts/restore.sh --list                                            # dumps on Drive + dates of deleted photos
infra/scripts/restore.sh db-<date>.sql.gz --photos                         # database + all photos from Drive (media/current)
infra/scripts/restore.sh db-<date>.sql.gz --photos --removed <date>        # ... + photos deleted on <date> (from --list)
infra/scripts/restore.sh db-<date>.sql.gz media-<date>.tar.gz              # database + local photo archive (last 2 nights)
infra/scripts/restore.sh db-<date>.sql.gz                                  # database only, photos unchanged
```

The dump is downloaded from Drive if it is not on the server. `--photos` restores the **current** photo set (the mirror has no history beyond the deleted photos in `media/removed/`), so with an older dump some listings may point to photos deleted since; add `--removed <date>` for those. It downloads the photos to the server first (needs free space ≈ photo size).

On a **new** server: steps 5–8, then 14.1 and 14.2 with the **same** password and salt, then `restore.sh --list` and `restore.sh db-<date>.sql.gz --photos`.

### 14.5 Restore by hand on a Mac (no server needed)

1. `brew install rclone`. Create `gdrive` with `rclone config` (same answers as 14.1 step 1, but answer `y` to the browser question). Create `gdrive-crypt` interactively exactly as in 14.2 step 2, pasting your saved password and salt at the hidden prompts. With `drive.file` rclone only sees files made by the same rclone app: keep client_id empty on both machines.
2. Download:

   ```bash
   rclone lsl gdrive-crypt: --max-depth 1 | sort -k2,3        # dumps: pick a date
   mkdir -p ~/propertyhub-restore && cd ~/propertyhub-restore
   rclone copy gdrive-crypt: . --max-depth 1 --include 'db-<date>.sql.gz'
   rclone copy gdrive-crypt:media/current media              # all current photos
   rclone lsf gdrive-crypt:media/removed                     # optional: dates with deleted photos
   rclone copy gdrive-crypt:media/removed/<date> media       # optional: photos deleted on <date>
   ```
3. Database into a throw-away MySQL (Docker Desktop or Colima):

   ```bash
   docker run -d --name ph-restore -e MYSQL_ROOT_PASSWORD=restore -e MYSQL_DATABASE=propertyhub -p 3307:3306 mysql:8.4
   sleep 30
   gunzip -c db-<date>.sql.gz | docker exec -i ph-restore mysql -uroot -prestore propertyhub
   docker exec -it ph-restore mysql -uroot -prestore propertyhub -e 'SELECT COUNT(*) FROM properties'
   ```
4. Photos are now in `media/` (folders `<year>/<month>/<id>/thumb|card|large.jpg`).
5. To put them on a server, 14.4 is simpler (it downloads from Drive itself). Delete `~/propertyhub-restore` and `docker rm -f ph-restore` afterwards (it holds personal data).

### 14.6 Monthly restore drill

Once a month (and each milestone, ADR-012): 14.5 steps 2–4 with last night's backup; check that the row count looks right and a few photos open. Note the date in `docs/project-status.md`. A backup that was never restored is not a backup.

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
| Photos upload but show broken | `https://api.example.in/media/<year>/<month>/<id>/card.jpg` must open (on staging after the Access login); `MEDIA_PUBLIC_BASE_URL` empty or `https://api.example.in/media/`; blocked by the CSP: `VITE_MEDIA_ORIGIN=https://api.example.in` in Pages, redeploy |
| `429 Too Many Requests` on login | Too many OTP attempts from one network: wait a few minutes |
| Backup log: rclone error | As `deploy`, `rclone lsf gdrive-crypt:` must work. `invalid_grant` / token expired: redo 14.1 step 1 and `rclone config reconnect gdrive:`. `storageQuotaExceeded`: Drive full, see 14.3 Space |
| Backup log: `WARNING: disk ... full` | See 14.3 Space |
| Backup log: `lists no files but the backup has some` / `Photo mirror stopped` | Photos missing or mass-deleted on the server: check `/media/` on the site before anything else; if intended, rerun once with `MEDIA_BACKUP_MAX_DELETE=<higher>` |
| Photos show `403` (uploaded before 2026-12-11 on staging) | Old uploads were owner-only: `docker compose -f infra/docker-compose.prod.yml --env-file infra/.env.prod run --rm --no-deps --entrypoint find backend /app/data/media -type f -exec chmod 644 {} +` |
| Disk full | `df -h`; old images: `docker image prune -f`; lower `BACKUP_KEEP_DAYS` (14.3) |
| Out of memory | `free -h`; upgrade to KVM 2 in the Hostinger panel (no reinstall needed) |
| Locked out of SSH | Hostinger panel > VPS > Browser terminal |

## 18. Later (optional): photos in Cloudflare R2

Not part of the start (R2 needs a payment card). Switch when photo traffic or disk use grows; the code is ready (`MEDIA_STORAGE=r2`, ADR-009). Backups stay on Drive.

Each R2 token is scoped to one bucket:

| Token | Permission | Bucket | Used by | Stored in |
|---|---|---|---|---|
| `media` | Object Read & Write | `propertyhub-media` only | backend uploads/deletes, `migrate-media-to-r2.sh`, `restore.sh --r2-media` | `infra/.env.prod` (`R2_*`) |
| `media-read` | Object Read only | `propertyhub-media` only | nightly photo mirror (`backup-photos.sh`) | host rclone config (remote `r2-media-ro`) |

The backend container only receives the four `R2_*` values; backup credentials are never in `.env.prod`.

1. Cloudflare > **R2** > **Create bucket** `propertyhub-media` (location Automatic).
2. Bucket > **Settings > Custom Domains > Connect Domain** > `media.example.in`. Leave the **r2.dev** URL **disabled**.
3. R2 > **Manage API tokens > Create API token** `media`: **Object Read & Write**, specific bucket `propertyhub-media` only. Note Access Key ID, Secret Access Key and the **Account ID**. A second token `media-read`: **Object Read only**, same bucket; on the server as `deploy`: `rclone config create r2-media-ro s3 provider=Cloudflare access_key_id=<id> secret_access_key=<secret> endpoint=https://<account-id>.r2.cloudflarestorage.com no_check_bucket=true`.
4. `.env.prod`: uncomment `R2_*`, `MEDIA_STORAGE=r2`, `MEDIA_PUBLIC_BASE_URL=https://media.example.in/`, `MEDIA_BACKUP_SOURCE=r2-media-ro:propertyhub-media`. The backend refuses to start when an `R2_*` value is missing (the log names it, never a value).
5. Pages: `VITE_MEDIA_ORIGIN=https://media.example.in`, redeploy. No CORS rule is needed (`<img>` does not use CORS).
6. Cloudflare > **Rules > Transform Rules > Modify Response Header** `media nosniff`: Hostname equals `media.example.in` > **Set static** `X-Content-Type-Options` = `nosniff`. Check: `curl -sI https://media.example.in/<key> | grep -i x-content-type`.

**Move the existing photos** (the database stores relative keys only, so no database change):

```bash
infra/scripts/migrate-media-to-r2.sh            # dry run, with R2_* set and still MEDIA_STORAGE=local
infra/scripts/migrate-media-to-r2.sh --apply    # copies and checks every file
# set MEDIA_STORAGE=r2 + MEDIA_PUBLIC_BASE_URL (step 4), then:
infra/scripts/deploy.sh --no-pull
infra/scripts/migrate-media-to-r2.sh --apply    # uploads made in between (idempotent, never deletes)
```

Keep the `media` volume until the site has run on R2 for a while.

**Backups with R2:** `backup-photos.sh` then mirrors the bucket instead of the volume into `BACKUP_REMOTE/media/current/` (Drive, encrypted); photos deleted or replaced in the bucket move to `media/removed/<date>/` and are kept 30 days; more than `MEDIA_BACKUP_MAX_DELETE` (200) removals at once, or an empty bucket listing, stop the mirror with an error. Restore photos into the bucket: `infra/scripts/restore.sh --r2-media` (dry run), then `--r2-media --apply`.

| Problem (R2) | What to do |
|---|---|
| Backend log `app.media.storage=r2 needs these environment variables` | Fill in the named `R2_*` settings, `deploy.sh --no-pull` |
| Photos broken | `https://media.example.in/<key>` must open (custom domain connected); `VITE_MEDIA_ORIGIN` set in Pages |
| Upload 500, log mentions S3/R2 `403` | The `media` token lacks access to `propertyhub-media`, or `R2_MEDIA_BUCKET` is wrong |
| Backup log `lists no files but the backup has some` | `MEDIA_BACKUP_SOURCE` wrong or the `media-read` token cannot list: `rclone lsf r2-media-ro:propertyhub-media` |
