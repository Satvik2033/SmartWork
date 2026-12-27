package com.smartwork.erp.dao;

import com.smartwork.erp.domain.Models.Rating;

import java.util.Optional;

public interface RatingDao {
    Optional<Rating> findByEmployee(long employeeId);

    void save(Rating rating);
}
