# Run PropertyHub4U locally with one script

`scripts/local.sh` starts and stops the whole application on your computer:

| Part | Address | What it is |
|---|---|---|
| Website | http://localhost:5173 | React app (Vite dev server) |
| Backend API | http://localhost:8080 | Spring Boot, profile `local` |
| Database | localhost:3306 | MySQL 8.4 in Docker (container `propertyhub-local-mysql-1`) |

It works on **macOS and Linux** (bash 3.2 or newer, so the macOS default shell is fine). Windows: use WSL 2 (Ubuntu) and the same commands.

---

## 1. One-time setup (before the first run)

The script runs the app; it does not install tools or create your settings. Do these once, as described in [`run-locally.md`](run-locally.md):

1. **Install the tools** ([step 1](run-locally.md#1-install-the-tools-once)): Git, Java JDK 25, Node.js 22+, Docker (Docker Desktop **or** Colima).
2. **Tell Maven where Java 25 is**: create `~/.m2/toolchains.xml` ([step 1.1](run-locally.md#11-tell-maven-where-java-25-is-maven-toolchains)).
3. **Get the code**: `git clone git@github.com:deepoosandy/propertyhub.git` ([step 2](run-locally.md#2-get-the-code)).
4. **Create `infra/.env`** ([step 3](run-locally.md#3-create-your-settings-file-infraenv-once)):
   ```bash
   cd ~/Projects/propertyhub          # or wherever you cloned it
   cp infra/.env.example infra/.env
   ```
   Then open `infra/.env` and fill in at least:

   | Setting | What to put |
   |---|---|
   | `MYSQL_USER`, `MYSQL_PASSWORD`, `MYSQL_ROOT_PASSWORD` | Any values (local only). Needed the first time the database is created |
   | `JWT_SECRET` | Output of `openssl rand -base64 48` |
   | `OTP_DEV_CODE` | The 6-digit code you will type at login (no SMS is sent locally) |
   | `ADMIN_PHONES` | Your mobile as `+91XXXXXXXXXX`; that account becomes admin |
   | `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` |
   | `MSG91_*`, `RAZORPAY_*` | Leave empty |

   `infra/.env` holds secrets and is ignored by Git. Never commit or share it. The script reads it but never prints its values.

5. **Make sure the script is executable** (it already is in Git; only needed if you copied the file another way):
   ```bash
   chmod +x scripts/local.sh
   ```

---

## 2. How to call the script

The shell only finds commands in folders listed in `PATH`, so `local.sh start` on its own gives `command not found`. Use one of these:

**a) From the project folder (simplest)**
```bash
cd ~/Projects/propertyhub
scripts/local.sh start
```

**b) With the full path, from any folder**
```bash
~/Projects/propertyhub/scripts/local.sh start
```

**c) Add the scripts folder to your PATH once, then type `local.sh` anywhere**

| Your shell (see the prompt or run `echo $SHELL`) | Run once |
|---|---|
| zsh (macOS default, prompt ends with `%`) | `echo 'export PATH="$HOME/Projects/propertyhub/scripts:$PATH"' >> ~/.zshrc && source ~/.zshrc` |
| bash (prompt like `bash-3.2$`) | `echo 'export PATH="$HOME/Projects/propertyhub/scripts:$PATH"' >> ~/.bash_profile && source ~/.bash_profile` |

Change `$HOME/Projects/propertyhub` if your copy is elsewhere. After that:
```bash
local.sh start
```

---

## 3. Commands

| Command | What it does |
|---|---|
| `scripts/local.sh start` | Starts database → backend → website, waits until each is ready, prints the address. Running it again when everything is up just says "already running". `start` is also the default: `scripts/local.sh` alone does the same |
| `scripts/local.sh demo` | Website only, with built-in fake data. No Docker, no backend, nothing saved. Good for a quick look at screens |
| `scripts/local.sh status` | Shows whether the website, backend and database are running and healthy |
| `scripts/local.sh logs backend` | Shows the last 50 lines of the backend log and follows new lines. **Ctrl + C** to leave (the app keeps running) |
| `scripts/local.sh logs web` | The same for the website log |
| `scripts/local.sh stop` | Stops website, backend and database. **Your data is kept** |
| `scripts/local.sh restart` | `stop` then `start` (use after changing `infra/.env` or pulling new code) |
| `scripts/local.sh help` | Short command list |

---

## 4. What `start` does, step by step

1. **Docker**: if Colima is installed and Docker is not reachable, it runs `colima start` and points Docker at Colima. With Docker Desktop, open the app first (the script cannot start it).
2. **Settings**: loads `infra/.env`. Missing file → it stops and tells you how to create it.
3. **Database**:
   - Container already exists (normal case) → starts it. All your local data is there.
   - First run → creates it with `docker compose -f infra/docker-compose.local.yml --env-file infra/.env up -d` (this needs the `MYSQL_*` values).
   - Waits up to 2 minutes until MySQL reports *healthy*.
4. **Backend**: `./mvnw spring-boot:run` with the `local` profile, in the background.
   - First run downloads Maven dependencies: several minutes. Later starts take about 20–60 seconds.
   - On start-up Flyway creates/updates all tables and loads cities, localities and plans.
   - Waits (up to 6 minutes) for `http://localhost:8080/actuator/health` to say `UP`. If the log shows a start-up failure, the script prints the last 25 lines and stops.
5. **Website**: runs `npm ci` the first time (when `frontend/node_modules` is missing), then `npm run dev` in the background, and waits until http://localhost:5173 answers.
6. Prints what to do next.

The backend and website keep running after the script ends, also when you close the terminal. Stop them with `scripts/local.sh stop`.

Typical output:
```
==> Waiting for the database…
 ok Database ready (localhost:3306)
==> Starting the backend API (first run downloads dependencies, can take minutes)…
 ok Backend ready  http://localhost:8080
==> Starting the website (real mode)…
 ok Website ready  http://localhost:5173

 ok PropertyHub4U is running: open http://localhost:5173
```

---

## 5. Using the app

Open **http://localhost:5173**. If you see an old logo or colours, hard-reload: **Cmd + Shift + R** (Windows/Linux: Ctrl + Shift + R).

| To do | How |
|---|---|
| Log in | Any 10-digit mobile number, then the `OTP_DEV_CODE` from `infra/.env`. Wait 30 seconds before asking a new code for the same number |
| Admin | Log in with the number in `ADMIN_PHONES` → Admin area (review queue, brokers, users, plans) |
| Post a property | "Post property" → wizard → submit; approve it as admin (Admin → Review queue); then it appears in search |
| Become a broker | Me → Account → Broker profile → save; as admin: Admin → Brokers → Verify; log back in as the broker: CRM unlocks |
| Buy a plan or add-on | `/pricing` → Buy → Continue → **Pay** → a **"Test payment (local only)"** panel appears: Pay = success, Fail = failed payment. No money moves and Razorpay is not contacted locally |
| See SMS texts | No SMS is sent locally; they appear in the backend log (`scripts/local.sh logs backend`) |
| Uploaded photos | Stored in `backend/data/media/` |

**Demo mode** (`scripts/local.sh demo`): code **123456** for every number.

| Number | Role |
|---|---|
| 9999900000 | Admin |
| 9999900001 | Moderator |
| 9999900002 | Verified broker (CRM) |
| 9876543210 | Owner with sample listings |
| any other | New user |

---

## 6. Files the script uses

| Path | Purpose |
|---|---|
| `infra/.env` | Your local settings and secrets (Git-ignored) |
| `infra/docker-compose.local.yml` | Local MySQL definition |
| `.local/logs/backend.log` | Backend output (Git-ignored, overwritten on each start) |
| `.local/logs/web.log` | Website output (Git-ignored) |
| Docker volume of `propertyhub-local-mysql-1` | Your local database data; survives `stop` and restarts |

---

## 7. Common tasks

**Start the day / end the day**
```bash
scripts/local.sh start
scripts/local.sh stop
```

**After `git pull`** (new code or migrations)
```bash
scripts/local.sh restart
```
If `package-lock.json` changed, also refresh website packages once: `cd frontend && npm ci && cd ..`.

**After changing `infra/.env`** (e.g. a new `OTP_DEV_CODE`): `scripts/local.sh restart`.

**Wipe the local database** (all local data lost; tables come back empty with cities and plans on the next start):
```bash
scripts/local.sh stop
docker compose -f infra/docker-compose.local.yml --env-file infra/.env down -v
scripts/local.sh start
```

**Shut Docker down too** (Colima users, optional): `colima stop`.

**Run the tests** (not part of the script): see [run-locally.md §9](run-locally.md#9-run-the-tests).

---

## 8. Troubleshooting

| Message or problem | Cause and fix |
|---|---|
| `local.sh: command not found` | Call it with its folder: `scripts/local.sh start` from the project folder, or add it to PATH (section 2) |
| `Permission denied` | `chmod +x scripts/local.sh` |
| `Missing infra/.env` | Create it (section 1, step 4) |
| `Docker is not installed` / `Docker is not running` | Install Docker Desktop or Colima; open Docker Desktop, or run `colima start` |
| `Could not create the database. Check MYSQL_USER…` | A `MYSQL_*` line is empty in `infra/.env` (only matters the first time) |
| `Database did not become healthy` | `docker logs propertyhub-local-mysql-1` shows why. Often port 3306 is used by another MySQL: stop it, or set `MYSQL_PORT=3307` in `infra/.env` and wipe/recreate the database |
| `Backend failed to start` + log lines | Read the printed lines. Common: `No toolchain found … 25` (fix `~/.m2/toolchains.xml`), `Access denied for user` (database created with other passwords: put the old ones back or wipe it), `Migrations have failed validation` (wipe the local database), `JWT secret` (set `JWT_SECRET`) |
| `Backend not ready after 6 minutes` | First run on a slow connection: run `scripts/local.sh start` again; watch `scripts/local.sh logs backend` |
| `Backend already running on :8080` but the app misbehaves | Another program uses port 8080. Find it: `lsof -i :8080`, stop it, then `scripts/local.sh restart` |
| `Website did not start` | See `scripts/local.sh logs web`. Check `node -v` is 22+; delete `frontend/node_modules` and start again |
| `Port 5173 is in use` (demo) | Run `scripts/local.sh stop` first, then `demo` |
| Every page shows errors | The backend is not running or still starting: `scripts/local.sh status` |
| Login code rejected | Use exactly `OTP_DEV_CODE` from `infra/.env`; after changing it run `restart` |
| "Too soon" at login | Wait 30 seconds before asking another code for the same number |
| Old logo or colours | Hard reload: Cmd + Shift + R |

---

## 9. Without the script

The same steps by hand (three terminals: database, backend, website) are in [`run-locally.md`](run-locally.md) §4–§6. Deploying to a server is a different setup: see [`deploy.md`](deploy.md).
