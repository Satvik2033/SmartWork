# AI-assisted development notes

## Where and how AI was used

I used an AI coding assistant in VS Code to interpret the assignment, propose a layered Java architecture, draft the domain/DAO/service/API implementation, create the browser UI, tests, and documentation, and identify follow-up edge cases. The earlier one-file task demo in this workspace was replaced because it did not meet the assignment's candidate, role, privacy, and workflow requirements.

## How generated output was evaluated and changed

The first draft was not treated as a finished solution. I organized it into domain, DAO, service, security, and web layers; added focused DAO interfaces and file-backed implementations; added password hashing and session expiry; and enforced role checks at the service layer rather than relying on hidden UI controls. I added multi-criteria candidate filters, manager/direct-report scoping, private rating access, admin-only manual claim verification, shared point rules, reward redemption, and report periods.

I also reviewed and corrected issues found during implementation: zero-year candidate filters must be valid, JSON `null` fields must persist, invalid query inputs must return client errors, managers must not deactivate themselves while reports remain assigned, and employee ticket views must not call manager-only employee-list APIs. The API and service tests were added after these checks were identified.

## Validation

The delivered `test.bat` compiles with the installed JDK and runs automated service and HTTP tests. The tests exercise candidate CRUD and combined filters, authentication and password rotation, persistence, ticket-close awards, achievement review/duplicate prevention, direct-manager rating privacy, reward debit/fulfillment workflow, reports, and protected HTTP endpoints. The test suite uses a temporary data directory so it does not pollute application data.

## Recommendations deliberately not used

- I did not retain the one-file CRUD/AI task demo; it was too small to demonstrate the requested DAO boundaries and workforce workflows.
- I did not add an LLM that scores candidates, infers employee performance, or approves achievements. Those uses could expose sensitive personal information and introduce unreviewed bias. Ratings remain manager-owned; achievement evidence is manually checked by an administrator.
- I did not add a database/framework dependency because the project has only a JDK available and the assignment permits architecture choices. The local file DAO keeps the submission runnable, while the design document identifies relational transactions and indexed storage as the first production evolution.

No external AI service is called by the application. AI was used as a development aid; candidate, employee, rating, and achievement data stay in the local application.
