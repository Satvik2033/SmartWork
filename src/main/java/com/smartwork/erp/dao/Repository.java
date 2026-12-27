package com.smartwork.erp.dao;

import java.util.List;
import java.util.Optional;

public interface Repository<T> {
    long nextId();

    List<T> findAll();

    Optional<T> findById(long id);

    void save(T value);

    void delete(long id);
}
