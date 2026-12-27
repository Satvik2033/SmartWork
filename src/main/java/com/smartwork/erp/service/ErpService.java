package com.smartwork.erp.service;

import com.smartwork.erp.dao.AchievementDao;
import com.smartwork.erp.dao.CandidateDao;
import com.smartwork.erp.dao.EmployeeDao;
import com.smartwork.erp.dao.PointLedgerDao;
import com.smartwork.erp.dao.PointRuleDao;
import com.smartwork.erp.dao.RatingDao;
import com.smartwork.erp.dao.RedemptionDao;
import com.smartwork.erp.dao.RewardDao;
import com.smartwork.erp.dao.TicketDao;
import com.smartwork.erp.dao.file.FileRepositories.Bundle;
import com.smartwork.erp.domain.Models.Achievement;
import com.smartwork.erp.domain.Models.AchievementStatus;
import com.smartwork.erp.domain.Models.AchievementType;
import com.smartwork.erp.domain.Models.Candidate;
import com.smartwork.erp.domain.Models.CandidateStatus;
import com.smartwork.erp.domain.Models.Employee;
import com.smartwork.erp.domain.Models.PointEntry;
import com.smartwork.erp.domain.Models.PointRule;
import com.smartwork.erp.domain.Models.Rating;
import com.smartwork.erp.domain.Models.Redemption;
import com.smartwork.erp.domain.Models.Reward;
import com.smartwork.erp.domain.Models.Role;
import com.smartwork.erp.domain.Models.Ticket;
import com.smartwork.erp.domain.Models.TicketStatus;
import com.smartwork.erp.security.PasswordHasher;
import com.smartwork.erp.security.PasswordHasher.Credentials;
import com.smartwork.erp.security.SessionManager;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import static com.smartwork.erp.domain.Models.*;

public final class ErpService {
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Set<String> RULE_CATEGORIES = Set.of(
            "CERTIFICATION", "EXTRA_TICKET", "TIMELY_DELIVERY",
            "CLIENT_APPRECIATION", "MANAGER_APPRECIATION", "TICKET_CLOSED"
    );

    private final CandidateDao candidates;
    private final EmployeeDao employees;
    private final TicketDao tickets;
    private final AchievementDao achievements;
    private final RatingDao ratings;
    private final RewardDao rewards;
    private final RedemptionDao redemptions;
    private final PointLedgerDao pointLedger;
    private final PointRuleDao pointRules;
    private final SessionManager sessions;

    public ErpService(Bundle repositories) {
        candidates = repositories.candidates();
        employees = repositories.employees();
        tickets = repositories.tickets();
        achievements = repositories.achievements();
        ratings = repositories.ratings();
        rewards = repositories.rewards();
        redemptions = repositories.redemptions();
        pointLedger = repositories.pointLedger();
        pointRules = repositories.pointRules();
        sessions = new SessionManager(employees);
        initializePointRules();
    }

    public void initializeAdmin(String email, String password) {
        String normalizedEmail = email(email);
        if (password == null || password.length() < 10) {
            throw new IllegalArgumentException("Initial administrator password must be at least 10 characters");
        }
        Optional<Employee> existing = employees.findByEmail(normalizedEmail);
        if (existing.isPresent() && existing.get().role() != Role.ADMIN) {
            throw new IllegalStateException("ADMIN_EMAIL already belongs to a non-administrator account");
        }
        if (existing.isPresent()) {
            return;
        }
        Credentials credentials = PasswordHasher.create(password);
        employees.save(new Employee(employees.nextId(), "System Administrator", normalizedEmail,
                "Administrator", Role.ADMIN, null, true, credentials.salt(), credentials.hash(), Instant.now()));
    }

    public LoginResult login(String email, String password) {
        String normalizedEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        Employee employee = employees.findByEmail(normalizedEmail)
                .filter(Employee::active)
                .orElseThrow(() -> new ServiceException(401, "Email or password is incorrect"));
        boolean matches;
        try {
            matches = PasswordHasher.matches(password == null ? "" : password,
                    employee.passwordSalt(), employee.passwordHash());
        } catch (IllegalArgumentException e) {
            matches = false;
        }
        if (!matches) {
            throw new ServiceException(401, "Email or password is incorrect");
        }
        return new LoginResult(sessions.create(employee), employee);
    }

    public Optional<Employee> resolveSession(String token) {
        return sessions.resolve(token);
    }

    public void logout(String token) {
        sessions.revoke(token);
    }

    public void changePassword(Employee actor, String currentPassword, String newPassword) {
        requireAuthenticated(actor);
        if (newPassword == null || newPassword.length() < 10 || newPassword.length() > 200) {
            throw badRequest("New password must be between 10 and 200 characters");
        }
        if (!PasswordHasher.matches(currentPassword == null ? "" : currentPassword,
                actor.passwordSalt(), actor.passwordHash())) {
            throw new ServiceException(401, "Current password is incorrect");
        }
        Credentials credentials = PasswordHasher.create(newPassword);
        employees.save(new Employee(actor.id(), actor.fullName(), actor.email(), actor.title(),
                actor.role(), actor.managerId(), actor.active(), credentials.salt(),
                credentials.hash(), actor.createdAt()));
        sessions.revokeEmployee(actor.id());
    }

    public List<Candidate> searchCandidates(Employee actor, CandidateStatus status, String text,
                                            String location, String targetRole,
                                            Integer minimumExperience, Integer maximumExperience) {
        requireAny(actor, Role.ADMIN, Role.MANAGER);
        if (minimumExperience != null && minimumExperience < 0
                || maximumExperience != null && maximumExperience < 0) {
            throw badRequest("Experience filters cannot be negative");
        }
        if (minimumExperience != null && maximumExperience != null
                && minimumExperience > maximumExperience) {
            throw badRequest("Minimum experience cannot exceed maximum experience");
        }
        return candidates.search(text, status, location, targetRole,
                minimumExperience, maximumExperience);
    }

    public Candidate getCandidate(Employee actor, long id) {
        requireAny(actor, Role.ADMIN, Role.MANAGER);
        return candidates.findById(id).orElseThrow(() -> notFound("Candidate was not found"));
    }

    public Candidate createCandidate(Employee actor, CandidateInput input) {
        requireRole(actor, Role.ADMIN);
        validateCandidate(input);
        ensureUniqueCandidateEmail(input.email(), 0);
        Candidate candidate = new Candidate(candidates.nextId(), clean(input.fullName()),
                email(input.email()), clean(input.phone()), clean(input.targetRole()),
                clean(input.location()), input.experienceYears(), input.status(),
                clean(input.skills()), clean(input.notes()), Instant.now());
        candidates.save(candidate);
        return candidate;
    }

    public Candidate updateCandidate(Employee actor, long id, CandidateInput input) {
        requireRole(actor, Role.ADMIN);
        validateCandidate(input);
        Candidate existing = candidates.findById(id).orElseThrow(() -> notFound("Candidate was not found"));
        ensureUniqueCandidateEmail(input.email(), id);
        Candidate updated = new Candidate(id, clean(input.fullName()), email(input.email()),
                clean(input.phone()), clean(input.targetRole()), clean(input.location()),
                input.experienceYears(), input.status(), clean(input.skills()), clean(input.notes()),
                existing.createdAt());
        candidates.save(updated);
        return updated;
    }

    public void deleteCandidate(Employee actor, long id) {
        requireRole(actor, Role.ADMIN);
        if (candidates.findById(id).isEmpty()) {
            throw notFound("Candidate was not found");
        }
        candidates.delete(id);
    }

    public List<Employee> listEmployees(Employee actor, String text) {
        if (actor.role() == Role.ADMIN) {
            return filterEmployees(employees.findAll(), text);
        }
        requireRole(actor, Role.MANAGER);
        List<Employee> team = new ArrayList<>(employees.findByManager(actor.id()));
        team.add(actor);
        return filterEmployees(team, text);
    }

    public Employee getEmployee(Employee actor, long id) {
        Employee employee = employees.findById(id).orElseThrow(() -> notFound("Employee was not found"));
        if (actor.role() == Role.ADMIN || actor.id() == id) {
            return employee;
        }
        if (actor.role() == Role.MANAGER) {
            requireDirectReport(actor, id);
            return employee;
        }
        throw forbidden("Employees may only view their own account");
    }

    public Employee createEmployee(Employee actor, EmployeeInput input) {
        requireRole(actor, Role.ADMIN);
        validateEmployee(input, true);
        ensureUniqueEmployeeEmail(input.email(), 0);
        validateManager(input.managerId());
        Credentials credentials = PasswordHasher.create(input.password());
        Employee employee = new Employee(employees.nextId(), clean(input.fullName()), email(input.email()),
                clean(input.title()), input.role(), input.managerId(), input.active(), credentials.salt(),
                credentials.hash(), Instant.now());
        employees.save(employee);
        return employee;
    }

    public Employee updateEmployee(Employee actor, long id, EmployeeInput input) {
        requireRole(actor, Role.ADMIN);
        Employee existing = employees.findById(id).orElseThrow(() -> notFound("Employee was not found"));
        if (existing.role() == Role.ADMIN) {
            throw badRequest("Administrator accounts cannot be edited here");
        }
        validateEmployee(input, false);
        ensureUniqueEmployeeEmail(input.email(), id);
        validateManager(input.managerId());
        if (input.managerId() != null && input.managerId() == id) {
            throw badRequest("An employee cannot be their own manager");
        }
        if (existing.role() == Role.MANAGER && (input.role() != Role.MANAGER || !input.active())
                && !employees.findByManager(id).isEmpty()) {
            throw badRequest("Reassign this manager's direct reports before deactivating or changing their role");
        }
        String salt = existing.passwordSalt();
        String hash = existing.passwordHash();
        if (input.password() != null && !input.password().isBlank()) {
            if (input.password().length() < 10) {
                throw badRequest("Password must be at least 10 characters");
            }
            Credentials credentials = PasswordHasher.create(input.password());
            salt = credentials.salt();
            hash = credentials.hash();
        }
        Employee updated = new Employee(id, clean(input.fullName()), email(input.email()),
                clean(input.title()), input.role(), input.managerId(), input.active(),
                salt, hash, existing.createdAt());
        employees.save(updated);
        return updated;
    }

    public void deactivateEmployee(Employee actor, long id) {
        requireRole(actor, Role.ADMIN);
        Employee existing = employees.findById(id).orElseThrow(() -> notFound("Employee was not found"));
        if (existing.role() == Role.ADMIN) {
            throw badRequest("Administrator accounts cannot be deactivated here");
        }
        if (existing.role() == Role.MANAGER && !employees.findByManager(id).isEmpty()) {
            throw badRequest("Reassign this manager's direct reports before deactivating them");
        }
        employees.save(new Employee(existing.id(), existing.fullName(), existing.email(), existing.title(),
                existing.role(), existing.managerId(), false, existing.passwordSalt(),
                existing.passwordHash(), existing.createdAt()));
    }

    public List<Ticket> listTickets(Employee actor, Long employeeId) {
        if (actor.role() == Role.ADMIN) {
            return employeeId == null ? tickets.findAll() : tickets.findByEmployee(employeeId);
        }
        if (actor.role() == Role.MANAGER) {
            if (employeeId != null && employeeId != actor.id()) {
                requireDirectReport(actor, employeeId);
                return tickets.findByEmployee(employeeId);
            }
            List<Long> visibleIds = new ArrayList<>();
            visibleIds.add(actor.id());
            employees.findByManager(actor.id()).forEach(employee -> visibleIds.add(employee.id()));
            return tickets.findAll().stream().filter(ticket -> visibleIds.contains(ticket.assignedTo())).toList();
        }
        if (employeeId != null && employeeId != actor.id()) {
            throw forbidden("Employees may only view their own assigned tickets");
        }
        return tickets.findByEmployee(actor.id());
    }

    public Ticket createTicket(Employee actor, TicketInput input) {
        requireAny(actor, Role.ADMIN, Role.MANAGER);
        validateTicket(input);
        Employee assignee = activeEmployee(input.assignedTo());
        if (actor.role() == Role.MANAGER && assignee.id() != actor.id()) {
            requireDirectReport(actor, assignee.id());
        }
        Ticket ticket = new Ticket(tickets.nextId(), clean(input.title()), clean(input.description()),
                assignee.id(), actor.id(), input.dueDate(), TicketStatus.OPEN, Instant.now(), null);
        tickets.save(ticket);
        return ticket;
    }

    public synchronized Ticket updateTicket(Employee actor, long id, TicketUpdate input) {
        Ticket existing = tickets.findById(id).orElseThrow(() -> notFound("Ticket was not found"));
        if (actor.role() == Role.EMPLOYEE) {
            if (existing.assignedTo() != actor.id()) {
                throw forbidden("Employees may only update their own tickets");
            }
            if (existing.status() == TicketStatus.CLOSED && input.status() != TicketStatus.CLOSED) {
                throw badRequest("Closed tickets cannot be reopened");
            }
            return saveTicketStatus(existing, input.status());
        }
        requireAny(actor, Role.ADMIN, Role.MANAGER);
        if (actor.role() == Role.MANAGER && existing.assignedTo() != actor.id()) {
            requireDirectReport(actor, existing.assignedTo());
        }
        if (existing.status() == TicketStatus.CLOSED && input.status() != TicketStatus.CLOSED) {
            throw badRequest("Closed tickets cannot be reopened");
        }
        Employee assignee = activeEmployee(input.assignedTo());
        if (actor.role() == Role.MANAGER && assignee.id() != actor.id()) {
            requireDirectReport(actor, assignee.id());
        }
        Ticket updated = new Ticket(id, clean(input.title()), clean(input.description()),
                assignee.id(), existing.assignedBy(), input.dueDate(), input.status(),
                existing.createdAt(), existing.closedAt());
        return saveTicketStatus(updated, input.status());
    }

    public List<Achievement> listAchievements(Employee actor, AchievementStatus status,
                                              Long employeeId) {
        List<Achievement> visible;
        if (actor.role() == Role.ADMIN) {
            visible = achievements.findAll();
        } else if (actor.role() == Role.MANAGER) {
            if (employeeId == null) {
                List<Long> ids = employees.findByManager(actor.id()).stream().map(Employee::id).toList();
                visible = achievements.findAll().stream()
                        .filter(item -> item.employeeId() == actor.id() || ids.contains(item.employeeId())).toList();
            } else if (employeeId == actor.id()) {
                visible = achievements.findByEmployee(actor.id());
            } else {
                requireDirectReport(actor, employeeId);
                visible = achievements.findByEmployee(employeeId);
            }
        } else {
            if (employeeId != null && employeeId != actor.id()) {
                throw forbidden("Employees may only view their own achievement requests");
            }
            visible = achievements.findByEmployee(actor.id());
        }
        return status == null ? visible
                : visible.stream().filter(item -> item.status() == status).toList();
    }

    public Achievement submitAchievement(Employee actor, AchievementType type,
                                         String details, String evidence) {
        requireAny(actor, Role.EMPLOYEE, Role.MANAGER);
        requireText(details, "Details", 500);
        validateOptional(evidence, "Evidence URL", 500);
        Achievement achievement = new Achievement(achievements.nextId(), actor.id(), type,
                clean(details), clean(evidence), AchievementStatus.PENDING,
                Instant.now(), null, null, 0, "");
        achievements.save(achievement);
        return achievement;
    }

    public synchronized Achievement reviewAchievement(Employee actor, long id, boolean approve, String note) {
        requireRole(actor, Role.ADMIN);
        validateOptional(note, "Review note", 500);
        Achievement existing = achievements.findById(id)
                .orElseThrow(() -> notFound("Achievement request was not found"));
        if (existing.status() != AchievementStatus.PENDING) {
            throw badRequest("Only pending achievement requests can be reviewed");
        }
        int points = approve ? rulePoints(existing.type().name()) : 0;
        Achievement reviewed = new Achievement(existing.id(), existing.employeeId(), existing.type(),
                existing.details(), existing.evidence(),
                approve ? AchievementStatus.APPROVED : AchievementStatus.REJECTED,
                existing.submittedAt(), Instant.now(), actor.id(), points, clean(note));
        achievements.save(reviewed);
        if (approve && points > 0) {
            award(existing.employeeId(), points, existing.type().name(), existing.id());
        }
        return reviewed;
    }

    public Rating getRating(Employee actor, long employeeId) {
        requireRatingAccess(actor, employeeId);
        return ratings.findByEmployee(employeeId).orElseThrow(() -> notFound("No manager rating is available yet"));
    }

    public Rating saveRating(Employee actor, long employeeId, RatingInput input) {
        requireRole(actor, Role.MANAGER);
        requireDirectReport(actor, employeeId);
        validateRating(input);
        Rating rating = new Rating(employeeId, input.quality(), input.reliability(),
                input.communication(), input.delivery(), clean(input.managerComment()),
                actor.id(), Instant.now());
        ratings.save(rating);
        return rating;
    }

    public List<PointRule> listPointRules(Employee actor) {
        requireRole(actor, Role.ADMIN);
        return pointRules.findAll();
    }

    public PointRule updatePointRule(Employee actor, String category, int points) {
        requireRole(actor, Role.ADMIN);
        String normalized = category == null ? "" : category.trim().toUpperCase(Locale.ROOT);
        if (!RULE_CATEGORIES.contains(normalized)) {
            throw badRequest("Unknown point category");
        }
        if (points < 0 || points > 10_000) {
            throw badRequest("Points must be between 0 and 10000");
        }
        PointRule rule = new PointRule(normalized, points);
        pointRules.save(rule);
        return rule;
    }

    public List<Reward> listRewards(Employee actor) {
        if (actor.role() == Role.ADMIN) {
            return rewards.findAll();
        }
        return rewards.findAll().stream().filter(Reward::active).toList();
    }

    public Reward createReward(Employee actor, RewardInput input) {
        requireRole(actor, Role.ADMIN);
        validateReward(input);
        Reward reward = new Reward(rewards.nextId(), clean(input.name()), clean(input.description()),
                input.cost(), input.inventory(), input.active());
        rewards.save(reward);
        return reward;
    }

    public Reward updateReward(Employee actor, long id, RewardInput input) {
        requireRole(actor, Role.ADMIN);
        validateReward(input);
        if (rewards.findById(id).isEmpty()) {
            throw notFound("Reward was not found");
        }
        Reward reward = new Reward(id, clean(input.name()), clean(input.description()),
                input.cost(), input.inventory(), input.active());
        rewards.save(reward);
        return reward;
    }

    public synchronized Redemption redeem(Employee actor, long rewardId) {
        Reward reward = rewards.findById(rewardId).orElseThrow(() -> notFound("Reward was not found"));
        if (!reward.active() || reward.inventory() <= 0) {
            throw badRequest("This reward is not currently available");
        }
        int balance = pointsBalance(actor.id());
        if (balance < reward.cost()) {
            throw badRequest("Not enough points to redeem this reward");
        }
        Reward updatedReward = new Reward(reward.id(), reward.name(), reward.description(),
                reward.cost(), reward.inventory() - 1, reward.active());
        Redemption redemption = new Redemption(redemptions.nextId(), actor.id(), reward.id(),
                reward.name(), reward.cost(), Instant.now(), "PENDING", null, null);
        rewards.save(updatedReward);
        pointLedger.append(new PointEntry(pointLedger.nextId(), actor.id(),
                -reward.cost(), "REDEMPTION", redemption.id(), Instant.now()));
        redemptions.save(redemption);
        return redemption;
    }

    public List<Redemption> listRedemptions(Employee actor) {
        if (actor.role() == Role.ADMIN) {
            return redemptions.findAll();
        }
        return redemptions.findByEmployee(actor.id());
    }

    public Redemption fulfillRedemption(Employee actor, long id) {
        requireRole(actor, Role.ADMIN);
        Redemption existing = redemptions.findById(id)
                .orElseThrow(() -> notFound("Redemption was not found"));
        if (!existing.status().equals("PENDING")) {
            throw badRequest("Only pending redemptions can be fulfilled");
        }
        Redemption fulfilled = new Redemption(existing.id(), existing.employeeId(), existing.rewardId(),
                existing.rewardName(), existing.pointsCost(), existing.requestedAt(),
                "FULFILLED", Instant.now(), actor.id());
        redemptions.save(fulfilled);
        return fulfilled;
    }

    public List<Map<String, Object>> leaderboard(Employee actor, String period) {
        requireAuthenticated(actor);
        Instant from = periodStart(period);
        Map<Long, Integer> totals = new HashMap<>();
        pointLedger.findAll().stream()
                .filter(entry -> entry.delta() > 0 && !entry.occurredAt().isBefore(from))
                .forEach(entry -> totals.merge(entry.employeeId(), entry.delta(), Integer::sum));
        return employees.findAll().stream().filter(Employee::active)
                .map(employee -> Map.<String, Object>of(
                        "employeeId", employee.id(),
                        "name", employee.fullName(),
                        "points", totals.getOrDefault(employee.id(), 0)))
                .sorted(Comparator.<Map<String, Object>, Integer>comparing(
                        row -> (Integer) row.get("points")).reversed()
                        .thenComparing(row -> (String) row.get("name")))
                .limit(20).toList();
    }

    public Map<String, Object> report(Employee actor, String period, Long requestedEmployeeId) {
        long employeeId = requestedEmployeeId == null ? actor.id() : requestedEmployeeId;
        if (employeeId != actor.id()) {
            if (actor.role() != Role.MANAGER) {
                throw forbidden("Reports are only available for yourself or your direct reports");
            }
            requireDirectReport(actor, employeeId);
        }
        Instant from = periodStart(period);
        List<PointEntry> entries = pointLedger.findByEmployee(employeeId).stream()
                .filter(entry -> !entry.occurredAt().isBefore(from)).toList();
        int earned = entries.stream().mapToInt(entry -> Math.max(0, entry.delta())).sum();
        int redeemed = entries.stream().mapToInt(entry -> Math.max(0, -entry.delta())).sum();
        List<Ticket> employeeTickets = tickets.findByEmployee(employeeId);
        long opened = employeeTickets.stream().filter(ticket -> !ticket.createdAt().isBefore(from)).count();
        List<Ticket> closedTickets = employeeTickets.stream().filter(ticket -> ticket.closedAt() != null
                && !ticket.closedAt().isBefore(from)).toList();
        long onTime = closedTickets.stream().filter(ticket -> ticket.dueDate() == null
                || !ticket.closedAt().atZone(ZoneId.systemDefault()).toLocalDate().isAfter(ticket.dueDate())).count();
        return Map.of("period", period, "employeeId", employeeId, "ticketsCreated", opened,
                "ticketsClosed", closedTickets.size(), "onTimeClosures", onTime,
                "pointsEarned", earned, "pointsRedeemed", redeemed,
                "netPoints", earned - redeemed);
    }

    public int pointsBalance(long employeeId) {
        return pointLedger.findByEmployee(employeeId).stream().mapToInt(PointEntry::delta).sum();
    }

    public record LoginResult(String token, Employee employee) {
    }

    public record CandidateInput(String fullName, String email, String phone, String targetRole,
                                 String location, int experienceYears, CandidateStatus status,
                                 String skills, String notes) {
    }

    public record EmployeeInput(String fullName, String email, String title, Role role,
                                Long managerId, boolean active, String password) {
    }

    public record TicketInput(String title, String description, long assignedTo, LocalDate dueDate) {
    }

    public record TicketUpdate(String title, String description, long assignedTo,
                               LocalDate dueDate, TicketStatus status) {
    }

    public record RatingInput(int quality, int reliability, int communication,
                              int delivery, String managerComment) {
    }

    public record RewardInput(String name, String description, int cost, int inventory, boolean active) {
    }

    private void initializePointRules() {
        Map<String, Integer> defaults = Map.of(
                "CERTIFICATION", 100,
                "EXTRA_TICKET", 40,
                "TIMELY_DELIVERY", 30,
                "CLIENT_APPRECIATION", 50,
                "MANAGER_APPRECIATION", 25,
                "TICKET_CLOSED", 10
        );
        Set<String> existing = pointRules.findAll().stream().map(PointRule::category)
                .collect(java.util.stream.Collectors.toSet());
        defaults.forEach((category, points) -> {
            if (!existing.contains(category)) {
                pointRules.save(new PointRule(category, points));
            }
        });
    }

    private void validateCandidate(CandidateInput input) {
        requireText(input.fullName(), "Candidate name", 120);
        email(input.email());
        validateOptional(input.phone(), "Phone", 40);
        requireText(input.targetRole(), "Target role", 120);
        validateOptional(input.location(), "Location", 120);
        if (input.experienceYears() < 0 || input.experienceYears() > 60) {
            throw badRequest("Experience must be between 0 and 60 years");
        }
        if (input.status() == null) {
            throw badRequest("Candidate status is required");
        }
        validateOptional(input.skills(), "Skills", 500);
        validateOptional(input.notes(), "Notes", 2000);
    }

    private void validateEmployee(EmployeeInput input, boolean creating) {
        requireText(input.fullName(), "Employee name", 120);
        email(input.email());
        requireText(input.title(), "Job title", 120);
        if (input.role() == null || input.role() == Role.ADMIN) {
            throw badRequest("New employees must have the MANAGER or EMPLOYEE role");
        }
        if (creating && (input.password() == null || input.password().length() < 10)) {
            throw badRequest("Password must be at least 10 characters");
        }
        if (input.password() != null && input.password().length() > 200) {
            throw badRequest("Password is too long");
        }
    }

    private void validateTicket(TicketInput input) {
        requireText(input.title(), "Ticket title", 160);
        validateOptional(input.description(), "Ticket description", 2000);
        if (input.assignedTo() <= 0) {
            throw badRequest("A valid assignee is required");
        }
    }

    private void validateRating(RatingInput input) {
        for (int score : List.of(input.quality(), input.reliability(),
                input.communication(), input.delivery())) {
            if (score < 1 || score > 5) {
                throw badRequest("Rating metrics must be between 1 and 5");
            }
        }
        validateOptional(input.managerComment(), "Manager comment", 1000);
    }

    private void validateReward(RewardInput input) {
        requireText(input.name(), "Reward name", 120);
        validateOptional(input.description(), "Reward description", 1000);
        if (input.cost() <= 0 || input.cost() > 1_000_000) {
            throw badRequest("Reward cost must be between 1 and 1000000");
        }
        if (input.inventory() < 0 || input.inventory() > 1_000_000) {
            throw badRequest("Reward inventory must be between 0 and 1000000");
        }
    }

    private void ensureUniqueCandidateEmail(String value, long exceptId) {
        String normalized = email(value);
        boolean exists = candidates.findAll().stream().anyMatch(candidate ->
                candidate.id() != exceptId && candidate.email().equalsIgnoreCase(normalized));
        if (exists) {
            throw new ServiceException(409, "A candidate with this email already exists");
        }
    }

    private void ensureUniqueEmployeeEmail(String value, long exceptId) {
        String normalized = email(value);
        boolean exists = employees.findByEmail(normalized)
                .filter(employee -> employee.id() != exceptId).isPresent();
        if (exists) {
            throw new ServiceException(409, "An employee with this email already exists");
        }
    }

    private void validateManager(Long managerId) {
        if (managerId == null) {
            return;
        }
        Employee manager = employees.findById(managerId)
                .orElseThrow(() -> badRequest("Manager was not found"));
        if (!manager.active() || manager.role() != Role.MANAGER) {
            throw badRequest("The selected manager must be an active manager");
        }
    }

    private Employee activeEmployee(long id) {
        Employee employee = employees.findById(id)
                .orElseThrow(() -> badRequest("Assignee was not found"));
        if (!employee.active()) {
            throw badRequest("Assignee is inactive");
        }
        return employee;
    }

    private void requireDirectReport(Employee manager, long employeeId) {
        Employee target = employees.findById(employeeId)
                .orElseThrow(() -> notFound("Employee was not found"));
        if (target.managerId() == null || target.managerId() != manager.id()) {
            throw forbidden("Managers may only access their direct reports");
        }
    }

    private void requireRatingAccess(Employee actor, long employeeId) {
        if (actor.id() == employeeId) {
            return;
        }
        if (actor.role() == Role.MANAGER) {
            requireDirectReport(actor, employeeId);
            return;
        }
        throw forbidden("Ratings are private to the employee and their direct manager");
    }

    private Ticket saveTicketStatus(Ticket ticket, TicketStatus requestedStatus) {
        Instant closedAt = ticket.closedAt();
        if (requestedStatus == TicketStatus.CLOSED && closedAt == null) {
            closedAt = Instant.now();
        }
        Ticket saved = new Ticket(ticket.id(), ticket.title(), ticket.description(),
                ticket.assignedTo(), ticket.assignedBy(), ticket.dueDate(),
                requestedStatus, ticket.createdAt(), closedAt);
        tickets.save(saved);
        if (requestedStatus == TicketStatus.CLOSED && ticket.closedAt() == null) {
            int points = rulePoints("TICKET_CLOSED");
            if (points > 0) {
                award(saved.assignedTo(), points, "TICKET_CLOSED", saved.id());
            }
        }
        return saved;
    }

    private void award(long employeeId, int points, String source, long referenceId) {
        pointLedger.append(new PointEntry(pointLedger.nextId(), employeeId, points,
                source, referenceId, Instant.now()));
    }

    private int rulePoints(String category) {
        return pointRules.findAll().stream()
                .filter(rule -> rule.category().equals(category))
                .mapToInt(PointRule::points).findFirst().orElse(0);
    }

    private Instant periodStart(String period) {
        LocalDate today = LocalDate.now();
        LocalDate start = switch (period == null ? "monthly" : period.toLowerCase(Locale.ROOT)) {
            case "weekly" -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case "monthly" -> today.withDayOfMonth(1);
            case "yearly" -> today.withDayOfYear(1);
            case "all-time" -> LocalDate.of(1970, 1, 1);
            default -> throw badRequest("Period must be weekly, monthly, yearly, or all-time");
        };
        return start.atStartOfDay(ZoneId.systemDefault()).toInstant();
    }

    private List<Employee> filterEmployees(List<Employee> source, String text) {
        String search = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
        return source.stream().filter(Employee::active)
                .filter(employee -> search.isEmpty()
                        || employee.fullName().toLowerCase(Locale.ROOT).contains(search)
                        || employee.email().toLowerCase(Locale.ROOT).contains(search)
                        || employee.title().toLowerCase(Locale.ROOT).contains(search))
                .toList();
    }

    private static void requireAuthenticated(Employee actor) {
        if (actor == null) {
            throw new ServiceException(401, "Authentication is required");
        }
    }

    private static void requireRole(Employee actor, Role role) {
        requireAuthenticated(actor);
        if (actor.role() != role) {
            throw forbidden("This action is not permitted for your role");
        }
    }

    private static void requireAny(Employee actor, Role... roles) {
        requireAuthenticated(actor);
        for (Role role : roles) {
            if (actor.role() == role) {
                return;
            }
        }
        throw forbidden("This action is not permitted for your role");
    }

    private static String email(String value) {
        if (value == null) {
            throw badRequest("Email is required");
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() > 254 || !EMAIL.matcher(normalized).matches()) {
            throw badRequest("Enter a valid email address");
        }
        return normalized;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static void requireText(String value, String label, int maximum) {
        if (value == null || value.isBlank()) {
            throw badRequest(label + " is required");
        }
        if (value.trim().length() > maximum) {
            throw badRequest(label + " must be " + maximum + " characters or fewer");
        }
    }

    private static void validateOptional(String value, String label, int maximum) {
        if (value != null && value.trim().length() > maximum) {
            throw badRequest(label + " must be " + maximum + " characters or fewer");
        }
    }

    private static ServiceException badRequest(String message) {
        return new ServiceException(400, message);
    }

    private static ServiceException forbidden(String message) {
        return new ServiceException(403, message);
    }

    private static ServiceException notFound(String message) {
        return new ServiceException(404, message);
    }
}
