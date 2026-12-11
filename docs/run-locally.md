# Run PropertyHub4U locally

Step-by-step guide to run the whole application (database, backend API, website) on your own computer, without any AI tools.

You end up with:

| Part | Address | Technology |
|---|---|---|
| Website | http://localhost:5173 | React + Vite (Node.js) |
| Backend API | http://localhost:8080 | Spring Boot (Java 25) |
| Database | localhost:3306 | MySQL 8.4 in Docker |

Commands are for **macOS** (zsh/bash). Linux is the same; Windows notes are at the end.

To put the site on a server (staging, then production), see [deploy.md](deploy.md).

---

**Quick way (after the one-time setup in steps 1–3):** one script starts and stops everything.

```bash
scripts/local.sh start     # database + backend + website, then open http://localhost:5173
scripts/local.sh demo      # website only with fake data (no backend, no database)
scripts/local.sh status    # what is running
scripts/local.sh logs backend   # follow the backend log (or: logs web); Ctrl+C to leave
scripts/local.sh stop      # stop everything (your data is kept)
```

Logs are in `.local/logs/`. Full guide to the script (calling it, every command, troubleshooting): [`local-run-script.md`](local-run-script.md). The manual steps below do the same thing one by one.

---

## 1. Install the tools (once)

| Tool | Version | macOS (Homebrew) | Check |
|---|---|---|---|
| Git | any | `brew install git` | `git --version` |
| Java JDK | **25** (exactly) | `brew install openjdk@25` | see step 1.1 |
| Node.js | 22 LTS or newer (tested on 26) | `brew install node` | `node -v` |
| Docker | Docker Desktop **or** Colima | `brew install colima docker docker-compose` | `docker ps` |

Maven does **not** need installing: the backend has its own wrapper (`./mvnw`).

### 1.1 Tell Maven where Java 25 is (Maven Toolchains)

The backend always builds with Java 25, even if your computer's default Java is different. Create `~/.m2/toolchains.xml` (once per computer):

```xml
<?xml version="1.0" encoding="UTF-8"?>
<toolchains>
  <toolchain>
    <type>jdk</type>
    <provides>
      <version>25</version>
    </provides>
    <configuration>
      <!-- Homebrew on Apple Silicon. Intel Mac: /usr/local/opt/openjdk@25. Linux: e.g. /usr/lib/jvm/java-25-openjdk -->
      <jdkHome>/opt/homebrew/opt/openjdk@25</jdkHome>
    </configuration>
  </toolchain>
</toolchains>
```

Maven itself also needs *a* Java to start (any version 17+). If `java -version` prints nothing, run:
`export JAVA_HOME=/opt/homebrew/opt/openjdk@25` (add it to `~/.zshrc` to keep it).

### 1.2 Start Docker

- **Docker Desktop:** open the app and wait until it says "running".
- **Colima** (free, lighter): `colima start` (once after every reboot), then
  `export DOCKER_HOST=unix://$HOME/.colima/default/docker.sock` (add to `~/.zshrc`).

Check: `docker ps` prints a table (maybe empty) and no error.

---

## 2. Get the code

```bash
git clone git@github.com:deepoosandy/propertyhub.git
cd propertyhub
```

All commands below start from this `propertyhub` folder unless they say otherwise.

---

## 3. Create your settings file `infra/.env` (once)

```bash
cp infra/.env.example infra/.env
```

Open `infra/.env` in an editor and set:

| Setting | What to put |
|---|---|
| `MYSQL_PASSWORD`, `MYSQL_ROOT_PASSWORD` | Any passwords you like (local only) |
| `JWT_SECRET` | Output of `openssl rand -base64 48` (one line) |
| `ADMIN_PHONES` | Your mobile in `+91XXXXXXXXXX` form; that account becomes admin on login. Several: comma-separated |
| `OTP_DEV_CODE` | The 6-digit code you will type at login (no real SMS is sent locally) |
| `CORS_ALLOWED_ORIGINS` | Leave `http://localhost:5173` |
| `MSG91_*`, `RAZORPAY_*` | Leave **empty**. Locally, SMS are only written to the backend log and payments use a built-in test gateway |

`infra/.env` holds secrets: it is ignored by Git. **Never commit it or share it.**

---

## 4. Start the database

```bash
docker compose -f infra/docker-compose.local.yml --env-file infra/.env up -d
```

Wait about 20 seconds, then check it says `healthy`:

```bash
docker compose -f infra/docker-compose.local.yml --env-file infra/.env ps
```

The data is kept in a Docker volume, so it survives restarts.

---

## 5. Start the backend API (terminal 1)

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

- The first run downloads dependencies (a few minutes).
- On start-up it creates/updates all database tables automatically (Flyway migrations) and loads the cities, localities and plans.
- Ready when the log shows `Started PropertyHubApplication`.
- Check in another terminal: `curl http://localhost:8080/actuator/health` → `{"status":"UP"}`.

Leave this terminal open. Stop with **Ctrl + C**.

---

## 6. Start the website (terminal 2)

```bash
cd frontend
npm ci          # first time, and after pulling changes to package-lock.json
npm run dev
```

Open **http://localhost:5173**. The website forwards `/api` calls to the backend on port 8080.

Leave this terminal open. Stop with **Ctrl + C**.

---

## 7. Use the app

1. **Log in:** click Login, enter any 10-digit mobile number, then the `OTP_DEV_CODE` from `infra/.env`.
2. **Admin:** log in with the number you put in `ADMIN_PHONES`. You then see the Admin area (listing review queue, broker verification, users, plans and prices).
3. **Post a property as an owner:** "Post property" → fill the wizard → submit. An admin approves it under Admin → Review queue; then it appears in search.
4. **Become a broker:** Me → Account → *Broker profile* → fill it in and confirm. The account is now a broker *pending verification*. Log in as admin → Admin → Brokers → **Verify**. Log back in as the broker: the **CRM** unlocks (free Pro plan during the launch offer).
5. **Plans:** see `/pricing`; admins edit prices and limits at `/admin/plans`.

Notes:
- After requesting an OTP, wait about 30 seconds before requesting another for the same number.
- SMS texts (OTP, reminders) are not sent locally; they appear in the backend log.
- Uploaded photos are stored in `backend/data/media/`.

---

## 8. Website only, without backend or database (demo mode)

Useful to look at screens quickly. All data is fake and nothing is saved.

```bash
cd frontend
VITE_USE_MOCKS=true npm run dev
```

Logins in demo mode (code **123456** for all):

| Number | Role |
|---|---|
| 9999900000 | Admin |
| 9999900001 | Moderator |
| 9999900002 | Verified broker (CRM) |
| 9876543210 | Owner with sample listings |
| any other | New user |

---

## 9. Run the tests

**Backend** (needs Docker running; it starts its own temporary MySQL):

```bash
cd backend
./mvnw verify
```

With Colima instead of Docker Desktop, use:

```bash
DOCKER_HOST=unix://$HOME/.colima/default/docker.sock \
TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock \
TESTCONTAINERS_RYUK_DISABLED=true ./mvnw verify
```

If Docker is not running, the database tests are **skipped** (shown as skipped, not passed).

**Website:**

```bash
cd frontend
npm run gen:api        # regenerate API types from docs/api-contract.yaml
npx tsc -b --noEmit    # type check
npm run lint
npm test               # unit/component tests
npm run build          # production build
```

---

## 10. Stop everything

1. **Ctrl + C** in the backend and website terminals.
2. Stop the database: `docker compose -f infra/docker-compose.local.yml --env-file infra/.env stop`
3. Colima users, optional: `colima stop`

**Start again later:** steps 4, 5 and 6 (`up -d`, backend, website).

**Wipe the local database** (all local data lost; tables are recreated on the next backend start):

```bash
docker compose -f infra/docker-compose.local.yml --env-file infra/.env down -v
```

---

## 11. Troubleshooting

| Problem | Fix |
|---|---|
| `No toolchain found ... version 25` | Java 25 not installed or `~/.m2/toolchains.xml` points to the wrong folder (step 1.1). Check the folder exists: `ls /opt/homebrew/opt/openjdk@25` |
| `required variable MYSQL_... is missing` / `set in infra/.env` | A `MYSQL_*` line is empty or missing in `infra/.env` (step 3), or you forgot `--env-file infra/.env` |
| `Cannot connect to the Docker daemon` | Start Docker Desktop, or `colima start` and set `DOCKER_HOST` (step 1.2) |
| `Port 3306 / 8080 / 5173 is already in use` | Something else uses the port. Find it: `lsof -i :8080`, stop it (`kill <PID>`). For MySQL you can instead set `MYSQL_PORT=3307` in `infra/.env` |
| Backend: `Access denied for user` | The database was created with other passwords. Either put the old ones back in `infra/.env` or wipe it (step 10) |
| Backend: `Validate failed: Migrations have failed validation` / checksum mismatch | Your local database was created by an older, unfinished version of a migration. Wipe the local database (step 10) and restart the backend |
| Backend: `JWT secret` error | `JWT_SECRET` is empty or too short (step 3) |
| Login: "Too soon" / `OTP_RESEND_TOO_SOON` | Wait 30 seconds before asking for a new code |
| Login: code rejected | Use exactly the `OTP_DEV_CODE` from `infra/.env` and restart the backend after changing it |
| Website shows errors on every page | The backend is not running or not ready yet (step 5) |
| Website shows old colours/logo | Hard reload: **Cmd + Shift + R** (Windows: Ctrl + Shift + R) |
| `npm ci` fails | Check `node -v` (22+). Delete `frontend/node_modules` and run `npm ci` again |

---

## 12. Windows notes

- Install Git, **JDK 25** (e.g. Eclipse Temurin), Node.js LTS and **Docker Desktop** (WSL 2 backend).
- In `toolchains.xml` use a Windows path, e.g. `C:\Program Files\Eclipse Adoptium\jdk-25`.
- Use `mvnw.cmd` instead of `./mvnw`, e.g. `mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=local`.
- Demo mode in PowerShell: `$env:VITE_USE_MOCKS="true"; npm run dev`.
- Easiest overall: run everything inside **WSL 2 (Ubuntu)** and follow the Linux/macOS commands.

---

## Where things are

| Folder | Contents |
|---|---|
| `backend/` | Spring Boot API (`backend/CLAUDE.md` has the developer conventions) |
| `frontend/` | React website |
| `infra/` | Docker Compose for local MySQL, `.env.example` |
| `docs/` | Requirements, architecture, API contract (`api-contract.yaml`), database design, screen designs, project status |
