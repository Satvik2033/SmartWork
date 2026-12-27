package com.smartwork.erp.dao;

import com.smartwork.erp.domain.Models.Achievement;

import java.util.List;

public interface AchievementDao extends Repository<Achievement> {
    List<Achievement> findByEmployee(long employeeId);
}
