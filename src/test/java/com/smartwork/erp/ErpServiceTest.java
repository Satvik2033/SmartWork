package com.smartwork.erp;

import com.smartwork.erp.dao.file.FileRepositories;
import com.smartwork.erp.util.Json;
import com.smartwork.erp.web.ApiServer;
import com.smartwork.erp.domain.Models.Achievement;
import com.smartwork.erp.domain.Models.AchievementType;
import com.smartwork.erp.domain.Models.Candidate;
import com.smartwork.erp.domain.Models.CandidateStatus;
import com.smartwork.erp.domain.Models.Employee;
import com.smartwork.erp.domain.Models.Rating;
import com.smartwork.erp.domain.Models.Redemption;
import com.smartwork.erp.domain.Models.Role;
import com.smartwork.erp.domain.Models.Ticket;
import com.smartwork.erp.domain.Models.TicketStatus;
import com.smartwork.erp.service.ErpService;
import com.smartwork.erp.service.ErpService.CandidateInput;
import com.smartwork.erp.service.ErpService.EmployeeInput;
import com.smartwork.erp.service.ErpService.RatingInput;
import com.smartwork.erp.service.ErpService.RewardInput;
import com.smartwork.erp.service.ErpService.TicketInput;
import com.smartwork.erp.service.ErpService.TicketUpdate;
import com.smartwork.erp.service.ServiceException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public final class ErpServiceTest {
    private ErpServiceTest() {
    }

    public static void main(String[] args) throws Exception {
        Path data = Files.createTempDirectory("smartwork-test-");
        try {
            testCandidateSearchAndCrud(data);
            testEmployeeWorkflowAndPrivacy(data);
            testHttpApi(data.resolve("http"));
            testPersistence(data);
            System.out.println("PASS: ERP service tests");
        } finally {
            try (var paths = Files.walk(data)) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            }
        }
    }

    private static void testCandidateSearchAndCrud(Path data) throws Exception {
        FileRepositories.Bundle repositories = FileRepositories.open(data);
        ErpService service = new ErpService(repositories);
        service.initializeAdmin("admin@smartwork.test", "AdminPassword123");
        Employee admin = repositories.employees().findByEmail("admin@smartwork.test").orElseThrow();

        Candidate first = service.createCandidate(admin, new CandidateInput(
                "Alex Rivera", "alex@example.test", "555-0100", "Java Engineer",
                "New York", 4, CandidateStatus.SCREENING, "Java, SQL", "Strong backend experience"));
        service.createCandidate(admin, new CandidateInput(
                "Taylor Chen", "taylor@example.test", "", "Product Designer",
                "Seattle", 7, CandidateStatus.NEW, "Figma, Research", ""));

        List<Candidate> filtered = service.searchCandidates(admin, CandidateStatus.SCREENING,
                "java", "new york", "engineer", 0, 5);
        check(filtered.size() == 1 && filtered.get(0).id() == first.id(),
                "Candidate search combines text, status, location, role and experience filters");
        check(service.searchCandidates(admin, null, null, null, null, 0, 0).isEmpty(),
                "Zero-year experience filter is valid");

        Candidate updated = service.updateCandidate(admin, first.id(), new CandidateInput(
                "Alex Rivera", "alex@example.test", "555-0111", "Senior Java Engineer",
                "New York", 5, CandidateStatus.INTERVIEW, "Java, SQL, AWS", "Interview scheduled"));
        check(updated.status() == CandidateStatus.INTERVIEW && updated.experienceYears() == 5,
                "Candidate update preserves and changes fields");
        expect(409, () -> service.createCandidate(admin, new CandidateInput(
                "Duplicate Candidate", "ALEX@example.test", "", "Engineer", "", 1,
                CandidateStatus.NEW, "", "")));
        expect(400, () -> service.searchCandidates(admin, null, null, null, null, 5, 2));
        expect(400, () -> service.createCandidate(admin, new CandidateInput(
                "Invalid", "invalid@example.test", "", "Engineer", "", -1,
                CandidateStatus.NEW, "", "")));
        service.deleteCandidate(admin, updated.id());
        expect(404, () -> service.getCandidate(admin, updated.id()));
    }

    private static void testEmployeeWorkflowAndPrivacy(Path data) throws Exception {
        FileRepositories.Bundle repositories = FileRepositories.open(data);
        ErpService service = new ErpService(repositories);
        Employee admin = repositories.employees().findByEmail("admin@smartwork.test").orElseThrow();
        Employee manager = service.createEmployee(admin, new EmployeeInput(
                "Morgan Manager", "morgan@example.test", "Engineering Manager",
                Role.MANAGER, null, true, "ManagerPassword123"));
        Employee employee = service.createEmployee(admin, new EmployeeInput(
                "Jamie Employee", "jamie@example.test", "Software Engineer",
                Role.EMPLOYEE, manager.id(), true, "EmployeePassword123"));
        Employee peer = service.createEmployee(admin, new EmployeeInput(
                "Riley Peer", "riley@example.test", "QA Engineer",
                Role.EMPLOYEE, manager.id(), true, "EmployeePassword123"));
        Employee otherManager = service.createEmployee(admin, new EmployeeInput(
                "Casey Manager", "casey@example.test", "Product Manager",
                Role.MANAGER, null, true, "ManagerPassword123"));

        ErpService.LoginResult firstLogin = service.login("jamie@example.test", "EmployeePassword123");
        check(firstLogin.employee().id() == employee.id(),
                "Employee login verifies password hashes");
        expect(401, () -> service.login("jamie@example.test", "wrong-password"));
        service.changePassword(employee, "EmployeePassword123", "NewEmployeePass123");
        expect(401, () -> service.login("jamie@example.test", "EmployeePassword123"));
        check(service.login("jamie@example.test", "NewEmployeePass123").employee().id() == employee.id(),
                "Employees can rotate their own password");
        check(service.resolveSession(firstLogin.token()).isEmpty(),
                "Password rotation revokes active sessions");

        Ticket ticket = service.createTicket(admin, new TicketInput(
                "Ship the release", "Complete release checklist", employee.id(), LocalDate.now()));
        Ticket closed = service.updateTicket(employee, ticket.id(),
                new TicketUpdate("", "", employee.id(), null, TicketStatus.CLOSED));
        check(closed.status() == TicketStatus.CLOSED, "Employee closes an assigned ticket");
        expect(400, () -> service.updateTicket(employee, ticket.id(),
                new TicketUpdate("", "", employee.id(), null, TicketStatus.OPEN)));
        check(service.pointsBalance(employee.id()) == 10, "Closing a ticket awards the shared rule points");

        service.updatePointRule(admin, "CERTIFICATION", 125);
        Achievement first = service.submitAchievement(employee, AchievementType.CERTIFICATION,
                "Completed cloud certification", "https://example.test/certificate");
        Achievement second = service.submitAchievement(peer, AchievementType.CERTIFICATION,
                "Completed security certification", "CERT-002");
        expect(403, () -> service.reviewAchievement(manager, first.id(), true, ""));
        expect(403, () -> service.listAchievements(peer, null, employee.id()));
        Achievement approved = service.reviewAchievement(admin, first.id(), true, "Certificate verified");
        Achievement otherApproved = service.reviewAchievement(admin, second.id(), true, "Verified");
        check(approved.awardedPoints() == 125 && otherApproved.awardedPoints() == 125,
                "A shared achievement rule awards the same points to different employees");
        expect(400, () -> service.reviewAchievement(admin, first.id(), true, "Duplicate approval"));
        check(service.pointsBalance(employee.id()) == 135, "Approved achievement awards points");

        Rating rating = service.saveRating(manager, employee.id(),
                new RatingInput(5, 4, 3, 4, "Consistently dependable"));
        check(rating.overall() == 4.0, "Manager rating computes an overall score");
        check(service.getRating(employee, employee.id()).overall() == 4.0,
                "Employee can see their own rating");
        check(service.getRating(manager, employee.id()).overall() == 4.0,
                "Direct manager can access the rating they manage");
        expect(403, () -> service.getRating(employee, peer.id()));
        expect(403, () -> service.getRating(admin, employee.id()));
        expect(403, () -> service.saveRating(otherManager, employee.id(),
                new RatingInput(1, 1, 1, 1, "")));

        service.createReward(admin, new RewardInput("Gift card", "Digital gift card", 50, 1, true));
        Redemption redemption = service.redeem(employee, 1);
        check(redemption.status().equals("PENDING") && service.pointsBalance(employee.id()) == 85,
                "Reward redemption deducts points and creates a fulfillment request");
        expect(400, () -> service.redeem(employee, 1));
        Map<String, Object> report = service.report(employee, "monthly", null);
        check(report.get("ticketsClosed").equals(1) && report.get("netPoints").equals(85),
                "Monthly employee report aggregates tickets and net points");
        List<Map<String, Object>> leaderboard = service.leaderboard(employee, "monthly");
        check(leaderboard.get(0).get("employeeId").equals(employee.id()),
                "Leaderboard ranks earned points without exposing ratings");
        expect(400, () -> service.deactivateEmployee(admin, manager.id()));
    }

    private static void testPersistence(Path data) throws Exception {
        FileRepositories.Bundle reopened = FileRepositories.open(data);
        check(reopened.employees().findByEmail("jamie@example.test").isPresent(),
                "Employee records persist on disk");
        check(reopened.ratings().findByEmployee(2).isEmpty(),
                "Missing employee rating remains absent");
        check(reopened.pointLedger().findAll().stream().anyMatch(entry -> entry.source().equals("REDEMPTION")),
                "Point ledger persists redemption entries");
        check(reopened.achievements().findAll().size() == 2,
                "Achievement review history persists");
    }

    private static void testHttpApi(Path data) throws Exception {
        FileRepositories.Bundle repositories = FileRepositories.open(data);
        ErpService service = new ErpService(repositories);
        service.initializeAdmin("api-admin@example.test", "ApiAdminPassword123");
        ApiServer server = new ApiServer(service, Path.of("."), 0);
        server.start();
        try {
            HttpClient client = HttpClient.newHttpClient();
            String base = "http://127.0.0.1:" + server.port();
            HttpResponse<String> page = send(client, base + "/", "GET", null, null);
            check(page.statusCode() == 200 && page.body().contains("SmartWork"),
                    "Web application serves its dashboard");

            HttpResponse<String> login = send(client, base + "/api/login", "POST", null,
                    "{\"email\":\"api-admin@example.test\",\"password\":\"ApiAdminPassword123\"}");
            check(login.statusCode() == 200, "Admin can authenticate through the HTTP API");
            String adminToken = (String) Json.object(Json.parse(login.body())).get("token");

            HttpResponse<String> candidate = send(client, base + "/api/candidates", "POST", adminToken,
                    "{\"fullName\":\"Sam Candidate\",\"email\":\"sam@example.test\","
                            + "\"targetRole\":\"Java Developer\",\"location\":\"Boston\","
                            + "\"experienceYears\":3,\"status\":\"NEW\",\"skills\":\"Java\"}");
            check(candidate.statusCode() == 201, "Candidate can be created through the HTTP API");
            HttpResponse<String> filtered = send(client,
                    base + "/api/candidates?status=NEW&location=Boston&minExperience=0&maxExperience=4",
                    "GET", adminToken, null);
            check(filtered.statusCode() == 200
                            && ((List<?>) Json.parse(filtered.body())).size() == 1,
                    "HTTP candidate endpoint applies multiple filters");
            HttpResponse<String> invalid = send(client,
                    base + "/api/candidates?minExperience=-1", "GET", adminToken, null);
            check(invalid.statusCode() == 400, "Invalid query filters return a client error");

            HttpResponse<String> managerResponse = send(client, base + "/api/employees", "POST", adminToken,
                    "{\"fullName\":\"API Manager\",\"email\":\"manager-api@example.test\","
                            + "\"title\":\"Manager\",\"role\":\"MANAGER\","
                            + "\"password\":\"ManagerPassword123\"}");
            long managerId = ((Number) Json.object(Json.parse(managerResponse.body())).get("id")).longValue();
            HttpResponse<String> employeeResponse = send(client, base + "/api/employees", "POST", adminToken,
                    "{\"fullName\":\"API Employee\",\"email\":\"employee-api@example.test\","
                            + "\"title\":\"Developer\",\"role\":\"EMPLOYEE\","
                            + "\"managerId\":" + managerId + ","
                            + "\"password\":\"EmployeePassword123\"}");
            check(employeeResponse.statusCode() == 201, "Admin can create an employee account");
            long employeeId = ((Number) Json.object(Json.parse(employeeResponse.body())).get("id")).longValue();
            HttpResponse<String> employeeView = send(client,
                    base + "/api/employees/" + employeeId,
                    "GET", adminToken, null);
            check(employeeView.statusCode() == 200,
                    "Employee detail GET returned " + employeeView.statusCode() + ": " + employeeView.body());
            check(!employeeView.body().contains("passwordHash"),
                    "Employee views must not expose credential hashes");
            HttpResponse<String> employeeLogin = send(client, base + "/api/login", "POST", null,
                    "{\"email\":\"employee-api@example.test\",\"password\":\"EmployeePassword123\"}");
            String employeeToken = (String) Json.object(Json.parse(employeeLogin.body())).get("token");
            HttpResponse<String> privateRating = send(client, base + "/api/ratings/" + managerId,
                    "GET", employeeToken, null);
            check(privateRating.statusCode() == 403,
                    "Employee HTTP request cannot inspect another employee's private rating");
            HttpResponse<String> unauthorized = send(client, base + "/api/candidates", "GET", null, null);
            check(unauthorized.statusCode() == 401, "Protected APIs require authentication");
        } finally {
            server.stop();
        }
    }

    private static HttpResponse<String> send(HttpClient client, String url, String method,
                                              String token, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                .timeout(java.time.Duration.ofSeconds(5));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        if (method.equals("GET")) {
            request.GET();
        } else {
            request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body));
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void expect(int expectedStatus, Runnable operation) {
        try {
            operation.run();
        } catch (ServiceException e) {
            check(e.statusCode() == expectedStatus,
                    "Expected status " + expectedStatus + " but got " + e.statusCode());
            return;
        }
        throw new AssertionError("Expected ServiceException with status " + expectedStatus);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
