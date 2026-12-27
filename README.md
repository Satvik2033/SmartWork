# SmartWork ERP

A smart erp system which is not limited to Enterprise Resource Planning but also act as Employee Recognition Platform. It combines candidate pipeline management with employee self-service, ticket delivery, private manager ratings, manually verified achievements, a shared-points leaderboard, and reward redemption.

## Run locally

Requirements: JDK 17 or newer. The app has no third-party runtime dependencies or build-tool requirement.

1. In PowerShell, change to this project folder.
2. Optionally set the initial administrator credentials **before the first run**:

   ```powershell
   $env:ADMIN_EMAIL = "admin@your-company.example"
   $env:ADMIN_PASSWORD = "use-a-unique-password-at-least-10-characters"
   ```

3. Start the app:

   ```powershell
   .\run.bat
   ```

   Or compile and run from PowerShell:

   ```powershell
   $classes = Join-Path $env:TEMP "smartwork-erp-classes"
   New-Item -ItemType Directory -Force $classes | Out-Null
   $sources = Get-ChildItem -Recurse src\main\java -Filter *.java | ForEach-Object { $_.FullName }
   javac -encoding UTF-8 -d $classes $sources
   java -XX:+UseSerialGC -Xms32m -Xmx128m -cp $classes com.smartwork.erp.Application
   ```

4. Open [http://localhost:8080](http://localhost:8080).

On a fresh data directory, the default administrator is `admin@smartwork.local` / `ChangeMe123!`. **Change this password immediately after signing in**, or configure a unique `ADMIN_PASSWORD` before first startup. The seed account is created only if no matching administrator exists; changing the environment variable later does not overwrite an existing credential.

### Configuration

| Variable | Default | Purpose |
| --- | --- | --- |
| `PORT` | `8080` | HTTP port |
| `DATA_DIR` | `data` | Directory containing the JSON-lines DAO files |
| `ADMIN_EMAIL` | `admin@smartwork.local` | Initial administrator email |
| `ADMIN_PASSWORD` | `ChangeMe123!` | Initial administrator password |

Employees and managers are created by an administrator in the Employees view. Employees change their password using the account menu. Managers only see direct reports.

## Automated tests

Run `.\test.bat` from PowerShell. It compiles production and test Java sources with `javac`, then runs the dependency-free test harness. Tests cover candidate filtering and CRUD, login/password handling, ticket-close points, admin-only achievement verification, rating privacy and manager scope, redemption and reports, DAO persistence, and HTTP authorization/API behavior.

## Main workflows

- **Candidates:** administrator-managed create, read, update, delete, free-text search, and combined status/location/role/experience filters.
- **Employees:** admin-managed employee accounts, roles, manager assignments, activation, and password credentials.
- **Tickets:** admins and managers assign work; employees can update only their own ticket status. Closing a ticket awards the configured shared ticket points once.
- **Achievements:** employees submit evidence. Only an administrator can manually approve/reject a pending submission; approval awards the category's shared rule points.
- **Ratings:** managers set four 1–5 metrics for direct reports. The employee and their direct manager can access the rating; administrators and peers cannot.
- **Recognition:** the leaderboard ranks awarded points by week, month, year, or all time. Reports summarize ticket activity and the point ledger.
- **Rewards:** employees redeem points for catalog items; points are deducted when a request is submitted and an administrator marks delivery fulfilled.

API routes and design decisions are documented in [TECHNICAL_DESIGN.md](./TECHNICAL_DESIGN.md). AI-assisted development details are in [AI_USAGE.md](./AI_USAGE.md).
