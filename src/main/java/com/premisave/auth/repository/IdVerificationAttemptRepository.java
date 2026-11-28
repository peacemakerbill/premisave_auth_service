package com.premisave.auth.repository;

import com.premisave.auth.entity.IdVerificationAttempt;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.LocalDateTime;

public interface IdVerificationAttemptRepository extends MongoRepository<IdVerificationAttempt, String> {

    long countByUserIdAndAtAfter(String userId, LocalDateTime since);
}
