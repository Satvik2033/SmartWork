package com.smartwork.erp.dao;

import com.smartwork.erp.domain.Models.Redemption;

import java.util.List;

public interface RedemptionDao extends Repository<Redemption> {
    List<Redemption> findByEmployee(long employeeId);
}
