package com.smartwork.erp.dao;

import com.smartwork.erp.domain.Models.Employee;

import java.util.List;
import java.util.Optional;

public interface EmployeeDao extends Repository<Employee> {
    Optional<Employee> findByEmail(String email);

    List<Employee> findByManager(long managerId);
}
