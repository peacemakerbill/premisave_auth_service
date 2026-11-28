package com.premisave.auth.repository;

import com.premisave.auth.entity.TechnicianProfile;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TechnicianProfileRepository extends MongoRepository<TechnicianProfile, String> {

    Optional<TechnicianProfile> findByUserId(String userId);

    List<TechnicianProfile> findByUserIdIn(Collection<String> userIds);
}
