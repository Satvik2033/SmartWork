package com.smartwork.erp.dao;

import com.smartwork.erp.domain.Models.PointEntry;

import java.util.List;

public interface PointLedgerDao {
    long nextId();

    List<PointEntry> findAll();

    List<PointEntry> findByEmployee(long employeeId);

    void append(PointEntry entry);
}
