package com.smartwork.erp.dao;

import com.smartwork.erp.domain.Models.Ticket;

import java.util.List;

public interface TicketDao extends Repository<Ticket> {
    List<Ticket> findByEmployee(long employeeId);
}
