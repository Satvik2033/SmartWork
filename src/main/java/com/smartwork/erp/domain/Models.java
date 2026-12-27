package com.smartwork.erp.domain;

import java.time.Instant;
import java.time.LocalDate;

public final class Models {
    private Models() {
    }

    public enum Role {
        ADMIN, MANAGER, EMPLOYEE
    }

    public enum CandidateStatus {
        NEW, SCREENING, INTERVIEW, OFFER, HIRED, REJECTED
    }

    public enum TicketStatus {
        OPEN, IN_PROGRESS, CLOSED
    }

    public enum AchievementType {
        CERTIFICATION, EXTRA_TICKET, TIMELY_DELIVERY, CLIENT_APPRECIATION, MANAGER_APPRECIATION
    }

    public enum AchievementStatus {
        PENDING, APPROVED, REJECTED
    }

    public record Candidate(long id, String fullName, String email, String phone,
                            String targetRole, String location, int experienceYears,
                            CandidateStatus status, String skills, String notes,
                            Instant createdAt) {
    }

    public record Employee(long id, String fullName, String email, String title,
                           Role role, Long managerId, boolean active, String passwordSalt,
                           String passwordHash, Instant createdAt) {
    }

    public record Ticket(long id, String title, String description, long assignedTo,
                         long assignedBy, LocalDate dueDate, TicketStatus status,
                         Instant createdAt, Instant closedAt) {
    }

    public record Achievement(long id, long employeeId, AchievementType type,
                             String details, String evidence, AchievementStatus status,
                             Instant submittedAt, Instant reviewedAt, Long reviewerId,
                             int awardedPoints, String reviewNote) {
    }

    public record Rating(long employeeId, int quality, int reliability,
                         int communication, int delivery, String managerComment,
                         long updatedBy, Instant updatedAt) {
        public double overall() {
            return (quality + reliability + communication + delivery) / 4.0;
        }
    }

    public record Reward(long id, String name, String description, int cost,
                         int inventory, boolean active) {
    }

    public record Redemption(long id, long employeeId, long rewardId, String rewardName,
                             int pointsCost, Instant requestedAt, String status,
                             Instant fulfilledAt, Long fulfilledBy) {
    }

    public record PointEntry(long id, long employeeId, int delta, String source,
                             long referenceId, Instant occurredAt) {
    }

    public record PointRule(String category, int points) {
    }
}
