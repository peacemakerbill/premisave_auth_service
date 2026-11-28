package com.premisave.auth.repository;

import com.premisave.auth.entity.TechnicianApplication;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface TechnicianApplicationRepository extends MongoRepository<TechnicianApplication, String> {

    Optional<TechnicianApplication> findFirstByApplicantIdOrderByCreatedAtDesc(String applicantId);
}
