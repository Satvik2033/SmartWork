package com.smartwork.erp.dao;

import com.smartwork.erp.domain.Models.PointRule;

import java.util.List;

public interface PointRuleDao {
    List<PointRule> findAll();

    void save(PointRule rule);
}
