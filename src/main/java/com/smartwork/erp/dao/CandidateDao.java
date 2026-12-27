package com.smartwork.erp.dao;

import com.smartwork.erp.domain.Models.Candidate;
import com.smartwork.erp.domain.Models.CandidateStatus;

import java.util.List;

public interface CandidateDao extends Repository<Candidate> {
    List<Candidate> search(String text, CandidateStatus status, String location,
                           String targetRole, Integer minimumExperience,
                           Integer maximumExperience);
}
