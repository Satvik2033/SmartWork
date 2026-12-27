# Technical and design notes

## Scope and structure

SmartWork is a single-process Java 17 application with a same-origin browser UI and JSON HTTP API. It uses only the JDK so a reviewer can build it with `javac`; the design keeps domain policy separate from transport and persistence.

```text
src/main/java/com/smartwork/erp/
  Application.java
  domain/Models.java
  dao/
    Repository.java
    CandidateDao.java, EmployeeDao.java, TicketDao.java, ...
    file/FileRepositories.java
  security/PasswordHasher.java, SessionManager.java
  service/ErpService.java, ServiceException.java
  util/Json.java
  web/ApiServer.java
src/test/java/com/smartwork/erp/ErpServiceTest.java
```

- **Domain:** immutable records and enums for candidates, employees, tickets, achievement claims, ratings, rewards, redemptions, point rules, and an append-only point ledger.
- **DAO contracts:** focused repository interfaces isolate query and persistence needs. Candidate search combines free text and independent filters at the DAO boundary.
- **Persistence:** `FileRepositories` implements the interfaces using separate UTF-8 JSON-lines files. Writes replace a temporary file atomically where the filesystem supports it. Data files contain password salts/hashes, never raw passwords.
- **Service:** `ErpService` owns input invariants, role checks, scoring policy, report periods, and cross-DAO workflows. `ApiServer` translates HTTP inputs/errors and builds safe response views; password hashes never leave the service.
- **UI:** a responsive, same-origin HTML/JavaScript admin and employee portal. User-controlled values are HTML-escaped before rendering.

The file-backed DAO is an intentionally small local/demo persistence choice, not a claim that multiple JSON files provide relational transactions. A failure between writes in a multi-record workflow (for example, reward inventory, point debit, and redemption record) can require reconciliation. The point ledger is append-only and keeps a reference to its source event to support that audit.

## Authorization and business rules

| Area | Access policy |
| --- | --- |
| Login and profile | Opaque in-memory bearer tokens expire after eight hours; inactive accounts cannot resolve sessions. |
| Candidate pipeline | Admins and managers can search/read; administrators alone create, edit, and delete. |
| Employee accounts | Administrators create/edit/deactivate accounts. Managers see their own direct reports. Manager accounts with reports cannot be deactivated/demoted until reporting lines are reassigned. |
| Tickets | Employees list/update only assigned tickets; managers operate on themselves and direct reports; administrators can operate across the organization. Closed tickets cannot be reopened. |
| Achievement claims | Employees/managers may submit their own claims. Administrators manually review pending claims. Review is one-way and awards the current shared rule once. |
| Ratings | Only the employee and that employee's direct manager can read a rating; only the direct manager can write it. The admin role does not bypass this privacy rule. |
| Points/rewards | Point rules are global by category. Reward redemption checks balance and inventory, writes a debit, and queues fulfillment. |

Passwords are salted and derived with PBKDF2-HMAC-SHA256. Password changes revoke the employee's active sessions. Request bodies are bounded; input is validated; common client errors return 4xx JSON. The server binds only to IPv4 loopback and sets `nosniff`, `no-store`, and `same-origin` referrer headers. There is no CORS configuration because the UI is served from the same origin. This prototype does not encrypt candidate/employee files at rest; protect the local data directory with OS access controls.

## API outline

All routes except `POST /api/login` require `Authorization: Bearer <token>`.

| Method and route | Purpose |
| --- | --- |
| `POST /api/login`, `POST /api/logout`, `GET /api/me`, `POST /api/me/password` | Authenticate, revoke session, view profile, rotate password |
| `GET/POST /api/candidates`, `GET/PUT/DELETE /api/candidates/{id}` | Candidate CRUD and filters: `search`, `status`, `location`, `targetRole`, `minExperience`, `maxExperience` |
| `GET/POST /api/employees`, `PUT/DELETE /api/employees/{id}` | Employee directory and account management; DELETE deactivates |
| `GET/POST /api/tickets`, `PUT /api/tickets/{id}` | Ticket assignment, status, close-time and automatic ticket-close points |
| `GET/POST /api/achievements`, `POST /api/achievements/{id}/review` | Employee claims and administrator verification |
| `GET /api/ratings/me`, `GET/PUT /api/ratings/{employeeId}` | Private employee rating and manager editing |
| `GET /api/leaderboard?period=weekly\|monthly\|yearly\|all-time` | Rank points awarded in the requested period |
| `GET /api/reports?period=weekly\|monthly\|yearly` | Ticket and point summary; employees see their own, managers may request a direct report |
| `GET/POST /api/rewards`, `PUT /api/rewards/{id}` | Reward catalog |
| `GET/POST /api/redemptions`, `POST /api/redemptions/{id}/fulfill` | Redeem points and record fulfillment |
| `GET /api/point-rules`, `PUT /api/point-rules/{category}`, `GET /api/points/balance` | Shared scoring rules (admin) and current user's balance |

## Growth and production evolution

For materially more users and records, retain the domain/service boundaries while replacing local files with PostgreSQL-backed DAOs and migrations. Add database constraints for unique emails, reporting relationships, positive inventory, and one rating per employee; use transactions for achievement approval and redemption so the ledger, inventory, and workflow state commit together.

Then:

1. Add bounded pagination, indexed filters, and stable sort cursors to candidate, ticket, and employee searches; avoid loading whole tables into memory.
2. Move the API into a managed Java web framework, add request/response DTO validation, OpenAPI, structured audit logging, metrics, tracing, and centralized configuration.
3. Use an OIDC identity provider, secure/rotating sessions, CSRF protection if cookie auth is used, HTTPS, rate limiting, lockout controls, and secrets management. Remove demo credentials and enforce password policy centrally.
4. Persist an immutable points ledger with idempotency keys and a transactional outbox. Process notifications, reward fulfillment, and report refreshes asynchronously.
5. Store evidence in access-controlled object storage rather than accepting arbitrary public links; apply retention and least-privilege policies to candidate and rating data.
6. Add backups, restore drills, data retention rules, monitoring/alerts, and a horizontally scalable stateless API. Use a cache only for read-heavy, non-sensitive projections such as a short-lived leaderboard snapshot.

An AI model is intentionally not used to set employee ratings, verify evidence, or determine awards. Those are sensitive employment decisions; the prototype keeps them manager/admin-reviewed and auditable.
