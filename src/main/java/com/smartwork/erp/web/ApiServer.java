package com.smartwork.erp.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.smartwork.erp.domain.Models.Achievement;
import com.smartwork.erp.domain.Models.AchievementStatus;
import com.smartwork.erp.domain.Models.AchievementType;
import com.smartwork.erp.domain.Models.Candidate;
import com.smartwork.erp.domain.Models.CandidateStatus;
import com.smartwork.erp.domain.Models.Employee;
import com.smartwork.erp.domain.Models.PointRule;
import com.smartwork.erp.domain.Models.Rating;
import com.smartwork.erp.domain.Models.Redemption;
import com.smartwork.erp.domain.Models.Reward;
import com.smartwork.erp.domain.Models.Role;
import com.smartwork.erp.domain.Models.Ticket;
import com.smartwork.erp.domain.Models.TicketStatus;
import com.smartwork.erp.service.ErpService;
import com.smartwork.erp.service.ErpService.CandidateInput;
import com.smartwork.erp.service.ErpService.EmployeeInput;
import com.smartwork.erp.service.ErpService.LoginResult;
import com.smartwork.erp.service.ErpService.RatingInput;
import com.smartwork.erp.service.ErpService.RewardInput;
import com.smartwork.erp.service.ErpService.TicketInput;
import com.smartwork.erp.service.ErpService.TicketUpdate;
import com.smartwork.erp.service.ServiceException;
import com.smartwork.erp.util.Json;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.smartwork.erp.domain.Models.*;

public final class ApiServer {
    private static final Logger LOGGER = Logger.getLogger(ApiServer.class.getName());
    private static final int MAX_BODY_BYTES = 64 * 1024;

    private final ErpService service;
    private final Path webRoot;
    private final HttpServer server;

    public ApiServer(ErpService service, Path webRoot, int port) throws IOException {
        this.service = service;
        this.webRoot = webRoot;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", this::handle);
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(1);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            if (path.equals("/") && method.equals("GET")) {
                serveIndex(exchange);
                return;
            }
            if (!path.startsWith("/api/")) {
                throw new ServiceException(404, "Route was not found");
            }
            route(exchange, path, method);
        } catch (ServiceException e) {
            sendJson(exchange, e.statusCode(), Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, Map.of("error", "Invalid request: " + safeMessage(e)));
        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "Request I/O failed", e);
            sendJson(exchange, 500, Map.of("error", "The request could not be completed"));
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Unhandled request failure", e);
            sendJson(exchange, 500, Map.of("error", "The request could not be completed"));
        } finally {
            exchange.close();
        }
    }

    private void route(HttpExchange exchange, String path, String method) throws IOException {
        if (path.equals("/api/login") && method.equals("POST")) {
            Map<String, Object> body = body(exchange);
            LoginResult result = service.login(text(body, "email", true), text(body, "password", true));
            sendJson(exchange, 200, map("token", result.token(), "employee", employeeView(result.employee())));
            return;
        }

        String token = bearerToken(exchange);
        Employee actor = service.resolveSession(token)
                .orElseThrow(() -> new ServiceException(401, "A valid login is required"));

        if (path.equals("/api/logout") && method.equals("POST")) {
            service.logout(token);
            sendJson(exchange, 200, Map.of("loggedOut", true));
        } else if (path.equals("/api/me/password") && method.equals("POST")) {
            Map<String, Object> input = body(exchange);
            service.changePassword(actor, text(input, "currentPassword", true),
                    text(input, "newPassword", true));
            service.logout(token);
            sendJson(exchange, 200, Map.of("passwordChanged", true));
        } else if (path.equals("/api/me") && method.equals("GET")) {
            sendJson(exchange, 200, employeeView(actor));
        } else if (path.equals("/api/candidates")) {
            candidates(exchange, method, actor);
        } else if (path.startsWith("/api/candidates/")) {
            candidate(exchange, method, actor, id(path, "/api/candidates/"));
        } else if (path.equals("/api/employees")) {
            employees(exchange, method, actor);
        } else if (path.startsWith("/api/employees/")) {
            employee(exchange, method, actor, id(path, "/api/employees/"));
        } else if (path.equals("/api/tickets")) {
            tickets(exchange, method, actor);
        } else if (path.startsWith("/api/tickets/")) {
            ticket(exchange, method, actor, id(path, "/api/tickets/"));
        } else if (path.equals("/api/achievements")) {
            achievements(exchange, method, actor);
        } else if (path.startsWith("/api/achievements/") && path.endsWith("/review")
                && method.equals("POST")) {
            String value = path.substring("/api/achievements/".length(),
                    path.length() - "/review".length());
            reviewAchievement(exchange, actor, parseId(value));
        } else if (path.startsWith("/api/ratings/")) {
            rating(exchange, method, actor, path.substring("/api/ratings/".length()));
        } else if (path.equals("/api/point-rules")) {
            pointRules(exchange, method, actor);
        } else if (path.startsWith("/api/point-rules/")) {
            updatePointRule(exchange, method, actor,
                    path.substring("/api/point-rules/".length()));
        } else if (path.equals("/api/leaderboard") && method.equals("GET")) {
            sendJson(exchange, 200, service.leaderboard(actor, query(exchange).get("period")));
        } else if (path.equals("/api/reports") && method.equals("GET")) {
            Map<String, String> parameters = query(exchange);
            sendJson(exchange, 200, service.report(actor, parameters.get("period"),
                    optionalLong(parameters.get("employeeId"), "employeeId")));
        } else if (path.equals("/api/points/balance") && method.equals("GET")) {
            sendJson(exchange, 200, Map.of("balance", service.pointsBalance(actor.id())));
        } else if (path.equals("/api/rewards")) {
            rewards(exchange, method, actor);
        } else if (path.startsWith("/api/rewards/")) {
            updateReward(exchange, method, actor, id(path, "/api/rewards/"));
        } else if (path.equals("/api/redemptions")) {
            redemptions(exchange, method, actor);
        } else if (path.startsWith("/api/redemptions/") && path.endsWith("/fulfill")
                && method.equals("POST")) {
            String value = path.substring("/api/redemptions/".length(),
                    path.length() - "/fulfill".length());
            sendJson(exchange, 200, redemptionView(service.fulfillRedemption(actor, parseId(value))));
        } else {
            throw new ServiceException(404, "Route was not found");
        }
    }

    private void candidates(HttpExchange exchange, String method, Employee actor) throws IOException {
        if (method.equals("GET")) {
            Map<String, String> query = query(exchange);
            sendJson(exchange, 200, service.searchCandidates(actor,
                    optionalEnum(query.get("status"), CandidateStatus.class),
                    query.get("search"), query.get("location"), query.get("targetRole"),
                    optionalInteger(query.get("minExperience"), "minExperience"),
                    optionalInteger(query.get("maxExperience"), "maxExperience"))
                    .stream().map(ApiServer::candidateView).toList());
        } else if (method.equals("POST")) {
            sendJson(exchange, 201, candidateView(service.createCandidate(actor, candidateInput(body(exchange)))));
        } else {
            throw new ServiceException(405, "Method not allowed");
        }
    }

    private void candidate(HttpExchange exchange, String method, Employee actor, long id) throws IOException {
        switch (method) {
            case "GET" -> sendJson(exchange, 200, candidateView(service.getCandidate(actor, id)));
            case "PUT" -> sendJson(exchange, 200,
                    candidateView(service.updateCandidate(actor, id, candidateInput(body(exchange)))));
            case "DELETE" -> {
                service.deleteCandidate(actor, id);
                sendJson(exchange, 200, Map.of("deleted", true));
            }
            default -> throw new ServiceException(405, "Method not allowed");
        }
    }

    private void employees(HttpExchange exchange, String method, Employee actor) throws IOException {
        if (method.equals("GET")) {
            sendJson(exchange, 200, service.listEmployees(actor, query(exchange).get("search"))
                    .stream().map(ApiServer::employeeView).toList());
        } else if (method.equals("POST")) {
            sendJson(exchange, 201, employeeView(service.createEmployee(actor, employeeInput(body(exchange), true))));
        } else {
            throw new ServiceException(405, "Method not allowed");
        }
    }

    private void employee(HttpExchange exchange, String method, Employee actor, long id) throws IOException {
        switch (method) {
            case "GET" -> sendJson(exchange, 200,
                    employeeView(service.getEmployee(actor, id)));
            case "PUT" -> sendJson(exchange, 200,
                    employeeView(service.updateEmployee(actor, id, employeeInput(body(exchange), false))));
            case "DELETE" -> {
                service.deactivateEmployee(actor, id);
                sendJson(exchange, 200, Map.of("deactivated", true));
            }
            default -> throw new ServiceException(405, "Method not allowed");
        }
    }

    private void tickets(HttpExchange exchange, String method, Employee actor) throws IOException {
        if (method.equals("GET")) {
            Long employeeId = optionalLong(query(exchange).get("employeeId"), "employeeId");
            sendJson(exchange, 200, service.listTickets(actor, employeeId)
                    .stream().map(ApiServer::ticketView).toList());
        } else if (method.equals("POST")) {
            Map<String, Object> input = body(exchange);
            TicketInput ticket = new TicketInput(text(input, "title", true),
                    text(input, "description", false), number(input, "assignedTo", 0),
                    optionalDate(text(input, "dueDate", false)));
            sendJson(exchange, 201, ticketView(service.createTicket(actor, ticket)));
        } else {
            throw new ServiceException(405, "Method not allowed");
        }
    }

    private void ticket(HttpExchange exchange, String method, Employee actor, long id) throws IOException {
        if (!method.equals("PUT")) {
            throw new ServiceException(405, "Method not allowed");
        }
        Map<String, Object> input = body(exchange);
        TicketStatus status = enumValue(input, "status", TicketStatus.class);
        TicketUpdate update;
        if (actor.role() == Role.EMPLOYEE) {
            update = new TicketUpdate("", "", actor.id(), null, status);
        } else {
            update = new TicketUpdate(text(input, "title", true),
                    text(input, "description", false), number(input, "assignedTo", 0),
                    optionalDate(text(input, "dueDate", false)), status);
        }
        sendJson(exchange, 200, ticketView(service.updateTicket(actor, id, update)));
    }

    private void achievements(HttpExchange exchange, String method, Employee actor) throws IOException {
        if (method.equals("GET")) {
            Map<String, String> query = query(exchange);
            sendJson(exchange, 200, service.listAchievements(actor,
                    optionalEnum(query.get("status"), AchievementStatus.class),
                    optionalLong(query.get("employeeId"), "employeeId"))
                    .stream().map(ApiServer::achievementView).toList());
        } else if (method.equals("POST")) {
            Map<String, Object> input = body(exchange);
            sendJson(exchange, 201, achievementView(service.submitAchievement(actor,
                    enumValue(input, "type", AchievementType.class),
                    text(input, "details", true), text(input, "evidence", false))));
        } else {
            throw new ServiceException(405, "Method not allowed");
        }
    }

    private void reviewAchievement(HttpExchange exchange, Employee actor, long id) throws IOException {
        Map<String, Object> input = body(exchange);
        Object approved = input.get("approved");
        if (!(approved instanceof Boolean value)) {
            throw new ServiceException(400, "approved must be true or false");
        }
        sendJson(exchange, 200, achievementView(service.reviewAchievement(actor, id,
                value, text(input, "note", false))));
    }

    private void rating(HttpExchange exchange, String method, Employee actor, String pathId) throws IOException {
        if (pathId.equals("me") && method.equals("GET")) {
            sendJson(exchange, 200, ratingView(service.getRating(actor, actor.id())));
            return;
        }
        long employeeId = parseId(pathId);
        if (method.equals("GET")) {
            sendJson(exchange, 200, ratingView(service.getRating(actor, employeeId)));
        } else if (method.equals("PUT")) {
            Map<String, Object> input = body(exchange);
            RatingInput rating = new RatingInput(number(input, "quality", -1),
                    number(input, "reliability", -1), number(input, "communication", -1),
                    number(input, "delivery", -1), text(input, "managerComment", false));
            sendJson(exchange, 200, ratingView(service.saveRating(actor, employeeId, rating)));
        } else {
            throw new ServiceException(405, "Method not allowed");
        }
    }

    private void pointRules(HttpExchange exchange, String method, Employee actor) throws IOException {
        if (!method.equals("GET")) {
            throw new ServiceException(405, "Method not allowed");
        }
        sendJson(exchange, 200, service.listPointRules(actor).stream().map(ApiServer::pointRuleView).toList());
    }

    private void updatePointRule(HttpExchange exchange, String method, Employee actor,
                                 String category) throws IOException {
        if (!method.equals("PUT")) {
            throw new ServiceException(405, "Method not allowed");
        }
        Map<String, Object> input = body(exchange);
        sendJson(exchange, 200, pointRuleView(service.updatePointRule(actor,
                category, number(input, "points", -1))));
    }

    private void rewards(HttpExchange exchange, String method, Employee actor) throws IOException {
        if (method.equals("GET")) {
            sendJson(exchange, 200, service.listRewards(actor).stream().map(ApiServer::rewardView).toList());
        } else if (method.equals("POST")) {
            sendJson(exchange, 201, rewardView(service.createReward(actor, rewardInput(body(exchange)))));
        } else {
            throw new ServiceException(405, "Method not allowed");
        }
    }

    private void updateReward(HttpExchange exchange, String method, Employee actor, long id) throws IOException {
        if (!method.equals("PUT")) {
            throw new ServiceException(405, "Method not allowed");
        }
        sendJson(exchange, 200, rewardView(service.updateReward(actor, id, rewardInput(body(exchange)))));
    }

    private void redemptions(HttpExchange exchange, String method, Employee actor) throws IOException {
        if (method.equals("GET")) {
            sendJson(exchange, 200, service.listRedemptions(actor).stream()
                    .map(ApiServer::redemptionView).toList());
        } else if (method.equals("POST")) {
            long rewardId = number(body(exchange), "rewardId", -1);
            sendJson(exchange, 201, redemptionView(service.redeem(actor, rewardId)));
        } else {
            throw new ServiceException(405, "Method not allowed");
        }
    }

    private Map<String, Object> body(HttpExchange exchange) throws IOException {
        byte[] bytes = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (bytes.length > MAX_BODY_BYTES) {
            throw new ServiceException(413, "Request body is too large");
        }
        try {
            return Json.object(Json.parse(new String(bytes, StandardCharsets.UTF_8)));
        } catch (IllegalArgumentException e) {
            throw new ServiceException(400, "Request body must be a valid JSON object");
        }
    }

    private static CandidateInput candidateInput(Map<String, Object> input) {
        return new CandidateInput(text(input, "fullName", true), text(input, "email", true),
                text(input, "phone", false), text(input, "targetRole", true),
                text(input, "location", false), number(input, "experienceYears", 0),
                enumValue(input, "status", CandidateStatus.class),
                text(input, "skills", false), text(input, "notes", false));
    }

    private static EmployeeInput employeeInput(Map<String, Object> input, boolean creating) {
        Long managerId = nullableLong(input.get("managerId"), "managerId");
        return new EmployeeInput(text(input, "fullName", true), text(input, "email", true),
                text(input, "title", true), enumValue(input, "role", Role.class),
                managerId, bool(input, "active", true),
                creating ? text(input, "password", true) : text(input, "password", false));
    }

    private static RewardInput rewardInput(Map<String, Object> input) {
        return new RewardInput(text(input, "name", true), text(input, "description", false),
                number(input, "cost", -1), number(input, "inventory", 0), bool(input, "active", true));
    }

    private void serveIndex(HttpExchange exchange) throws IOException {
        Path index = webRoot.resolve("index.html");
        if (!Files.isRegularFile(index)) {
            throw new ServiceException(500, "index.html was not found; start the server from the project folder");
        }
        byte[] content = Files.readAllBytes(index);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Referrer-Policy", "same-origin");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(200, content.length);
        exchange.getResponseBody().write(content);
    }

    private static void sendJson(HttpExchange exchange, int status, Object value) throws IOException {
        byte[] bytes = Json.stringify(value).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static String bearerToken(HttpExchange exchange) {
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new ServiceException(401, "A valid login is required");
        }
        return authorization.substring("Bearer ".length()).trim();
    }

    private static Map<String, String> query(HttpExchange exchange) {
        String raw = exchange.getRequestURI().getRawQuery();
        Map<String, String> result = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) {
            return result;
        }
        for (String pair : raw.split("&")) {
            String[] parts = pair.split("=", 2);
            String key = decode(parts[0]);
            String value = parts.length == 1 ? "" : decode(parts[1]);
            if (result.putIfAbsent(key, value) != null) {
                throw new ServiceException(400, "Duplicate query parameter: " + key);
            }
        }
        return result;
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private static long id(String path, String prefix) {
        if (!path.startsWith(prefix)) {
            throw new ServiceException(400, "Invalid record ID");
        }
        return parseId(path.substring(prefix.length()));
    }

    private static long parseId(String value) {
        try {
            long id = Long.parseLong(value);
            if (id <= 0) {
                throw new NumberFormatException();
            }
            return id;
        } catch (NumberFormatException e) {
            throw new ServiceException(400, "Record ID must be a positive number");
        }
    }

    private static String text(Map<String, Object> input, String field, boolean required) {
        Object value = input.get(field);
        if (value == null && !required) {
            return "";
        }
        if (!(value instanceof String text)) {
            throw new ServiceException(400, field + " must be text");
        }
        if (required && text.isBlank()) {
            throw new ServiceException(400, field + " is required");
        }
        return text;
    }

    private static int number(Map<String, Object> input, String field, int defaultValue) {
        Object value = input.get(field);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number number && number.doubleValue() == number.longValue()
                && number.longValue() >= Integer.MIN_VALUE
                && number.longValue() <= Integer.MAX_VALUE) {
            return number.intValue();
        }
        throw new ServiceException(400, field + " must be an integer");
    }

    private static Long optionalLong(String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            long result = Long.parseLong(value);
            if (result <= 0) {
                throw new NumberFormatException();
            }
            return result;
        } catch (NumberFormatException e) {
            throw new ServiceException(400, field + " must be a positive number");
        }
    }

    private static Long nullableLong(Object value, String field) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number && number.doubleValue() == number.longValue()
                && number.longValue() > 0) {
            return number.longValue();
        }
        throw new ServiceException(400, field + " must be a positive integer or null");
    }

    private static Integer optionalInteger(String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 0) {
                throw new NumberFormatException();
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new ServiceException(400, field + " must be a non-negative integer");
        }
    }

    private static boolean bool(Map<String, Object> input, String field, boolean defaultValue) {
        Object value = input.get(field);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Boolean result) {
            return result;
        }
        throw new ServiceException(400, field + " must be true or false");
    }

    private static LocalDate optionalDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (RuntimeException e) {
            throw new ServiceException(400, "dueDate must use YYYY-MM-DD format");
        }
    }

    private static <E extends Enum<E>> E enumValue(Map<String, Object> input, String field, Class<E> type) {
        Object value = input.get(field);
        if (!(value instanceof String text)) {
            throw new ServiceException(400, field + " is required");
        }
        try {
            return Enum.valueOf(type, text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ServiceException(400, "Invalid " + field + " value");
        }
    }

    private static <E extends Enum<E>> E optionalEnum(String value, Class<E> type) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ServiceException(400, "Invalid filter value");
        }
    }

    private static String safeMessage(IllegalArgumentException e) {
        return e.getMessage() == null ? "invalid value" : e.getMessage();
    }

    private static Map<String, Object> candidateView(Candidate item) {
        return map("id", item.id(), "fullName", item.fullName(), "email", item.email(),
                "phone", item.phone(), "targetRole", item.targetRole(), "location", item.location(),
                "experienceYears", item.experienceYears(), "status", item.status().name(),
                "skills", item.skills(), "notes", item.notes(), "createdAt", item.createdAt().toString());
    }

    private static Map<String, Object> employeeView(Employee item) {
        return map("id", item.id(), "fullName", item.fullName(), "email", item.email(),
                "title", item.title(), "role", item.role().name(), "managerId", item.managerId(),
                "active", item.active(), "createdAt", item.createdAt().toString());
    }

    private static Map<String, Object> ticketView(Ticket item) {
        return map("id", item.id(), "title", item.title(), "description", item.description(),
                "assignedTo", item.assignedTo(), "assignedBy", item.assignedBy(),
                "dueDate", item.dueDate() == null ? null : item.dueDate().toString(),
                "status", item.status().name(), "createdAt", item.createdAt().toString(),
                "closedAt", item.closedAt() == null ? null : item.closedAt().toString());
    }

    private static Map<String, Object> achievementView(Achievement item) {
        return map("id", item.id(), "employeeId", item.employeeId(), "type", item.type().name(),
                "details", item.details(), "evidence", item.evidence(), "status", item.status().name(),
                "submittedAt", item.submittedAt().toString(),
                "reviewedAt", item.reviewedAt() == null ? null : item.reviewedAt().toString(),
                "reviewerId", item.reviewerId(), "awardedPoints", item.awardedPoints(),
                "reviewNote", item.reviewNote());
    }

    private static Map<String, Object> ratingView(Rating item) {
        return map("employeeId", item.employeeId(), "quality", item.quality(),
                "reliability", item.reliability(), "communication", item.communication(),
                "delivery", item.delivery(), "overall", item.overall(),
                "managerComment", item.managerComment(), "updatedBy", item.updatedBy(),
                "updatedAt", item.updatedAt().toString());
    }

    private static Map<String, Object> pointRuleView(PointRule item) {
        return map("category", item.category(), "points", item.points());
    }

    private static Map<String, Object> rewardView(Reward item) {
        return map("id", item.id(), "name", item.name(), "description", item.description(),
                "cost", item.cost(), "inventory", item.inventory(), "active", item.active());
    }

    private static Map<String, Object> redemptionView(Redemption item) {
        return map("id", item.id(), "employeeId", item.employeeId(), "rewardId", item.rewardId(),
                "rewardName", item.rewardName(), "pointsCost", item.pointsCost(),
                "requestedAt", item.requestedAt().toString(), "status", item.status(),
                "fulfilledAt", item.fulfilledAt() == null ? null : item.fulfilledAt().toString(),
                "fulfilledBy", item.fulfilledBy());
    }

    private static Map<String, Object> map(Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) {
            result.put((String) values[i], values[i + 1]);
        }
        return result;
    }
}
