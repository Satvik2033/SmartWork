package com.smartwork.erp.dao.file;

import com.smartwork.erp.dao.AchievementDao;
import com.smartwork.erp.dao.CandidateDao;
import com.smartwork.erp.dao.EmployeeDao;
import com.smartwork.erp.dao.PointLedgerDao;
import com.smartwork.erp.dao.PointRuleDao;
import com.smartwork.erp.dao.RatingDao;
import com.smartwork.erp.dao.RedemptionDao;
import com.smartwork.erp.dao.RewardDao;
import com.smartwork.erp.dao.Repository;
import com.smartwork.erp.dao.TicketDao;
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
import com.smartwork.erp.util.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.ToLongFunction;

public final class FileRepositories {
    private FileRepositories() {
    }

    public static Bundle open(Path directory) throws IOException {
        Files.createDirectories(directory);
        return new Bundle(
                new CandidateTable(directory.resolve("candidates.jsonl")),
                new EmployeeTable(directory.resolve("employees.jsonl")),
                new TicketTable(directory.resolve("tickets.jsonl")),
                new AchievementTable(directory.resolve("achievements.jsonl")),
                new RatingTable(directory.resolve("ratings.jsonl")),
                new RewardTable(directory.resolve("rewards.jsonl")),
                new RedemptionTable(directory.resolve("redemptions.jsonl")),
                new LedgerTable(directory.resolve("points.jsonl")),
                new RuleTable(directory.resolve("point-rules.jsonl"))
        );
    }

    public record Bundle(CandidateDao candidates, EmployeeDao employees, TicketDao tickets,
                         AchievementDao achievements, RatingDao ratings, RewardDao rewards,
                         RedemptionDao redemptions, PointLedgerDao pointLedger,
                         PointRuleDao pointRules) {
    }

    private static final class CandidateTable extends FileTable<Candidate> implements CandidateDao {
        private CandidateTable(Path file) throws IOException {
            super(file, Candidate::id, FileRepositories::candidateMap, FileRepositories::candidate);
        }

        @Override
        public synchronized List<Candidate> search(String text, CandidateStatus status, String location,
                                                   String targetRole, Integer minimumExperience,
                                                   Integer maximumExperience) {
            String search = normalize(text);
            String normalizedLocation = normalize(location);
            String normalizedRole = normalize(targetRole);
            return findAll().stream()
                    .filter(candidate -> status == null || candidate.status() == status)
                    .filter(candidate -> normalizedLocation.isEmpty()
                            || normalize(candidate.location()).contains(normalizedLocation))
                    .filter(candidate -> normalizedRole.isEmpty()
                            || normalize(candidate.targetRole()).contains(normalizedRole))
                    .filter(candidate -> minimumExperience == null
                            || candidate.experienceYears() >= minimumExperience)
                    .filter(candidate -> maximumExperience == null
                            || candidate.experienceYears() <= maximumExperience)
                    .filter(candidate -> search.isEmpty()
                            || normalize(candidate.fullName()).contains(search)
                            || normalize(candidate.email()).contains(search)
                            || normalize(candidate.skills()).contains(search)
                            || normalize(candidate.targetRole()).contains(search))
                    .toList();
        }
    }

    private static final class EmployeeTable extends FileTable<Employee> implements EmployeeDao {
        private EmployeeTable(Path file) throws IOException {
            super(file, Employee::id, FileRepositories::employeeMap, FileRepositories::employee);
        }

        @Override
        public synchronized Optional<Employee> findByEmail(String email) {
            String normalized = normalize(email);
            return findAll().stream().filter(employee -> normalize(employee.email()).equals(normalized)).findFirst();
        }

        @Override
        public synchronized List<Employee> findByManager(long managerId) {
            return findAll().stream().filter(employee -> employee.managerId() != null
                    && employee.managerId() == managerId).toList();
        }
    }

    private static final class TicketTable extends FileTable<Ticket> implements TicketDao {
        private TicketTable(Path file) throws IOException {
            super(file, Ticket::id, FileRepositories::ticketMap, FileRepositories::ticket);
        }

        @Override
        public synchronized List<Ticket> findByEmployee(long employeeId) {
            return findAll().stream().filter(ticket -> ticket.assignedTo() == employeeId).toList();
        }
    }

    private static final class AchievementTable extends FileTable<Achievement> implements AchievementDao {
        private AchievementTable(Path file) throws IOException {
            super(file, Achievement::id, FileRepositories::achievementMap, FileRepositories::achievement);
        }

        @Override
        public synchronized List<Achievement> findByEmployee(long employeeId) {
            return findAll().stream().filter(item -> item.employeeId() == employeeId).toList();
        }
    }

    private static final class RatingTable implements RatingDao {
        private final FileTable<Rating> table;

        private RatingTable(Path file) throws IOException {
            table = new FileTable<>(file, Rating::employeeId,
                    FileRepositories::ratingMap, FileRepositories::rating);
        }

        @Override
        public Optional<Rating> findByEmployee(long employeeId) {
            return table.findById(employeeId);
        }

        @Override
        public void save(Rating rating) {
            table.save(rating);
        }
    }

    private static final class RewardTable extends FileTable<Reward> implements RewardDao {
        private RewardTable(Path file) throws IOException {
            super(file, Reward::id, FileRepositories::rewardMap, FileRepositories::reward);
        }
    }

    private static final class RedemptionTable extends FileTable<Redemption> implements RedemptionDao {
        private RedemptionTable(Path file) throws IOException {
            super(file, Redemption::id, FileRepositories::redemptionMap, FileRepositories::redemption);
        }

        @Override
        public synchronized List<Redemption> findByEmployee(long employeeId) {
            return findAll().stream().filter(item -> item.employeeId() == employeeId).toList();
        }
    }

    private static final class LedgerTable implements PointLedgerDao {
        private final FileTable<PointEntry> table;

        private LedgerTable(Path file) throws IOException {
            table = new FileTable<>(file, PointEntry::id,
                    FileRepositories::pointEntryMap, FileRepositories::pointEntry);
        }

        @Override
        public long nextId() {
            return table.nextId();
        }

        @Override
        public List<PointEntry> findAll() {
            return table.findAll();
        }

        @Override
        public List<PointEntry> findByEmployee(long employeeId) {
            return table.findAll().stream().filter(entry -> entry.employeeId() == employeeId).toList();
        }

        @Override
        public void append(PointEntry entry) {
            table.save(entry);
        }
    }

    private static final class RuleTable implements PointRuleDao {
        private static final List<String> KEYS = List.of(
                "CERTIFICATION", "EXTRA_TICKET", "TIMELY_DELIVERY",
                "CLIENT_APPRECIATION", "MANAGER_APPRECIATION", "TICKET_CLOSED"
        );
        private final FileTable<PointRule> table;

        private RuleTable(Path file) throws IOException {
            table = new FileTable<>(file, rule -> KEYS.indexOf(rule.category()) + 1,
                    rule -> object("category", rule.category(), "points", rule.points()),
                    map -> new PointRule(string(map, "category"), integer(map, "points")));
        }

        @Override
        public List<PointRule> findAll() {
            return table.findAll().stream()
                    .sorted((first, second) -> first.category().compareTo(second.category())).toList();
        }

        @Override
        public void save(PointRule rule) {
            table.save(rule);
        }
    }

    private static class FileTable<T> implements Repository<T> {
        private final Path file;
        private final ToLongFunction<T> id;
        private final Function<T, Map<String, Object>> encode;
        private final Function<Map<String, Object>, T> decode;
        private Map<Long, T> rows = new LinkedHashMap<>();
        private long nextId = 1;

        private FileTable(Path file, ToLongFunction<T> id,
                          Function<T, Map<String, Object>> encode,
                          Function<Map<String, Object>, T> decode) throws IOException {
            this.file = file;
            this.id = id;
            this.encode = encode;
            this.decode = decode;
            load();
        }

        @Override
        public synchronized long nextId() {
            return nextId++;
        }

        @Override
        public synchronized List<T> findAll() {
            return List.copyOf(rows.values());
        }

        @Override
        public synchronized Optional<T> findById(long valueId) {
            return Optional.ofNullable(rows.get(valueId));
        }

        @Override
        public synchronized void save(T value) {
            long valueId = id.applyAsLong(value);
            if (valueId <= 0) {
                throw new IllegalArgumentException("Record ID must be positive");
            }
            Map<Long, T> updated = new LinkedHashMap<>(rows);
            updated.put(valueId, value);
            persist(updated);
            rows = updated;
            nextId = Math.max(nextId, valueId + 1);
        }

        @Override
        public synchronized void delete(long valueId) {
            if (!rows.containsKey(valueId)) {
                return;
            }
            Map<Long, T> updated = new LinkedHashMap<>(rows);
            updated.remove(valueId);
            persist(updated);
            rows = updated;
        }

        private void load() throws IOException {
            if (!Files.exists(file)) {
                return;
            }
            long maxId = 0;
            try {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (line.isBlank()) {
                        continue;
                    }
                    T value = decode.apply(Json.object(Json.parse(line)));
                    long valueId = id.applyAsLong(value);
                    if (valueId <= 0 || rows.putIfAbsent(valueId, value) != null) {
                        throw new IOException("Duplicate or invalid record ID in " + file);
                    }
                    maxId = Math.max(maxId, valueId);
                }
            } catch (RuntimeException e) {
                throw new IOException("Unable to read persisted data from " + file, e);
            }
            nextId = maxId + 1;
        }

        private void persist(Map<Long, T> updated) {
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            List<String> lines = new ArrayList<>();
            updated.values().forEach(value -> lines.add(Json.stringify(encode.apply(value))));
            try {
                Files.write(temporary, lines, StandardCharsets.UTF_8);
                try {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                throw new PersistenceException("Unable to save data file " + file, e);
            }
        }
    }

    public static final class PersistenceException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        private PersistenceException(String message, IOException cause) {
            super(message, cause);
        }
    }

    private static Map<String, Object> candidateMap(Candidate item) {
        return object("id", item.id(), "fullName", item.fullName(), "email", item.email(),
                "phone", item.phone(), "targetRole", item.targetRole(), "location", item.location(),
                "experienceYears", item.experienceYears(), "status", item.status().name(),
                "skills", item.skills(), "notes", item.notes(), "createdAt", item.createdAt().toString());
    }

    private static Candidate candidate(Map<String, Object> map) {
        return new Candidate(number(map, "id"), string(map, "fullName"), string(map, "email"),
                string(map, "phone"), string(map, "targetRole"), string(map, "location"),
                integer(map, "experienceYears"), CandidateStatus.valueOf(string(map, "status")),
                string(map, "skills"), string(map, "notes"), instant(map, "createdAt"));
    }

    private static Map<String, Object> employeeMap(Employee item) {
        return object("id", item.id(), "fullName", item.fullName(), "email", item.email(),
                "title", item.title(), "role", item.role().name(), "managerId", item.managerId(),
                "active", item.active(), "passwordSalt", item.passwordSalt(),
                "passwordHash", item.passwordHash(), "createdAt", item.createdAt().toString());
    }

    private static Employee employee(Map<String, Object> map) {
        return new Employee(number(map, "id"), string(map, "fullName"), string(map, "email"),
                string(map, "title"), Role.valueOf(string(map, "role")), nullableNumber(map, "managerId"),
                bool(map, "active"), string(map, "passwordSalt"), string(map, "passwordHash"),
                instant(map, "createdAt"));
    }

    private static Map<String, Object> ticketMap(Ticket item) {
        return object("id", item.id(), "title", item.title(), "description", item.description(),
                "assignedTo", item.assignedTo(), "assignedBy", item.assignedBy(),
                "dueDate", item.dueDate() == null ? null : item.dueDate().toString(),
                "status", item.status().name(), "createdAt", item.createdAt().toString(),
                "closedAt", item.closedAt() == null ? null : item.closedAt().toString());
    }

    private static Ticket ticket(Map<String, Object> map) {
        return new Ticket(number(map, "id"), string(map, "title"), string(map, "description"),
                number(map, "assignedTo"), number(map, "assignedBy"), localDate(map, "dueDate"),
                TicketStatus.valueOf(string(map, "status")), instant(map, "createdAt"),
                instant(map, "closedAt"));
    }

    private static Map<String, Object> achievementMap(Achievement item) {
        return object("id", item.id(), "employeeId", item.employeeId(), "type", item.type().name(),
                "details", item.details(), "evidence", item.evidence(), "status", item.status().name(),
                "submittedAt", item.submittedAt().toString(),
                "reviewedAt", item.reviewedAt() == null ? null : item.reviewedAt().toString(),
                "reviewerId", item.reviewerId(), "awardedPoints", item.awardedPoints(),
                "reviewNote", item.reviewNote());
    }

    private static Achievement achievement(Map<String, Object> map) {
        return new Achievement(number(map, "id"), number(map, "employeeId"),
                AchievementType.valueOf(string(map, "type")), string(map, "details"),
                string(map, "evidence"), AchievementStatus.valueOf(string(map, "status")),
                instant(map, "submittedAt"), instant(map, "reviewedAt"), nullableNumber(map, "reviewerId"),
                integer(map, "awardedPoints"), string(map, "reviewNote"));
    }

    private static Map<String, Object> ratingMap(Rating item) {
        return object("employeeId", item.employeeId(), "quality", item.quality(),
                "reliability", item.reliability(), "communication", item.communication(),
                "delivery", item.delivery(), "managerComment", item.managerComment(),
                "updatedBy", item.updatedBy(), "updatedAt", item.updatedAt().toString());
    }

    private static Rating rating(Map<String, Object> map) {
        return new Rating(number(map, "employeeId"), integer(map, "quality"),
                integer(map, "reliability"), integer(map, "communication"),
                integer(map, "delivery"), string(map, "managerComment"),
                number(map, "updatedBy"), instant(map, "updatedAt"));
    }

    private static Map<String, Object> rewardMap(Reward item) {
        return object("id", item.id(), "name", item.name(), "description", item.description(),
                "cost", item.cost(), "inventory", item.inventory(), "active", item.active());
    }

    private static Reward reward(Map<String, Object> map) {
        return new Reward(number(map, "id"), string(map, "name"), string(map, "description"),
                integer(map, "cost"), integer(map, "inventory"), bool(map, "active"));
    }

    private static Map<String, Object> redemptionMap(Redemption item) {
        return object("id", item.id(), "employeeId", item.employeeId(), "rewardId", item.rewardId(),
                "rewardName", item.rewardName(), "pointsCost", item.pointsCost(),
                "requestedAt", item.requestedAt().toString(), "status", item.status(),
                "fulfilledAt", item.fulfilledAt() == null ? null : item.fulfilledAt().toString(),
                "fulfilledBy", item.fulfilledBy());
    }

    private static Redemption redemption(Map<String, Object> map) {
        return new Redemption(number(map, "id"), number(map, "employeeId"), number(map, "rewardId"),
                string(map, "rewardName"), integer(map, "pointsCost"), instant(map, "requestedAt"),
                string(map, "status"), instant(map, "fulfilledAt"), nullableNumber(map, "fulfilledBy"));
    }

    private static Map<String, Object> pointEntryMap(PointEntry item) {
        return object("id", item.id(), "employeeId", item.employeeId(), "delta", item.delta(),
                "source", item.source(), "referenceId", item.referenceId(),
                "occurredAt", item.occurredAt().toString());
    }

    private static PointEntry pointEntry(Map<String, Object> map) {
        return new PointEntry(number(map, "id"), number(map, "employeeId"), integer(map, "delta"),
                string(map, "source"), number(map, "referenceId"), instant(map, "occurredAt"));
    }

    private static Map<String, Object> object(Object... fields) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < fields.length; i += 2) {
            result.put((String) fields[i], fields[i + 1]);
        }
        return result;
    }

    private static String string(Map<String, Object> map, String field) {
        Object value = map.get(field);
        if (value instanceof String text) {
            return text;
        }
        throw new IllegalArgumentException("Invalid " + field + " in persisted data");
    }

    private static long number(Map<String, Object> map, String field) {
        Object value = map.get(field);
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalArgumentException("Invalid " + field + " in persisted data");
    }

    private static Long nullableNumber(Map<String, Object> map, String field) {
        Object value = map.get(field);
        return value == null ? null : number(map, field);
    }

    private static int integer(Map<String, Object> map, String field) {
        long value = number(map, field);
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid " + field + " in persisted data");
        }
        return (int) value;
    }

    private static boolean bool(Map<String, Object> map, String field) {
        Object value = map.get(field);
        if (value instanceof Boolean result) {
            return result;
        }
        throw new IllegalArgumentException("Invalid " + field + " in persisted data");
    }

    private static Instant instant(Map<String, Object> map, String field) {
        Object value = map.get(field);
        return value == null ? null : Instant.parse(string(map, field));
    }

    private static LocalDate localDate(Map<String, Object> map, String field) {
        Object value = map.get(field);
        return value == null ? null : LocalDate.parse(string(map, field));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
