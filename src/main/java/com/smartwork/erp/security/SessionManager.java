package com.smartwork.erp.security;

import com.smartwork.erp.dao.EmployeeDao;
import com.smartwork.erp.domain.Models.Employee;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class SessionManager {
    private static final long SESSION_SECONDS = 8 * 60 * 60;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmployeeDao employees;
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();

    public SessionManager(EmployeeDao employees) {
        this.employees = employees;
    }

    public String create(Employee employee) {
        byte[] token = new byte[32];
        RANDOM.nextBytes(token);
        String value = Base64.getUrlEncoder().withoutPadding().encodeToString(token);
        sessions.put(value, new Session(employee.id(), Instant.now().plusSeconds(SESSION_SECONDS)));
        return value;
    }

    public Optional<Employee> resolve(String token) {
        Session session = sessions.get(token);
        if (session == null) {
            return Optional.empty();
        }
        if (Instant.now().isAfter(session.expiresAt())) {
            sessions.remove(token);
            return Optional.empty();
        }
        Optional<Employee> employee = employees.findById(session.employeeId())
                .filter(Employee::active);
        if (employee.isEmpty()) {
            sessions.remove(token);
        }
        return employee;
    }

    public void revoke(String token) {
        sessions.remove(token);
    }

    public void revokeEmployee(long employeeId) {
        sessions.entrySet().removeIf(entry -> entry.getValue().employeeId() == employeeId);
    }

    private record Session(long employeeId, Instant expiresAt) {
    }
}
