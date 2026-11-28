package com.premisave.auth.repository;

import com.premisave.auth.entity.TechnicianRating;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface TechnicianRatingRepository extends MongoRepository<TechnicianRating, String> {

    List<TechnicianRating> findByTechnicianIdOrderByCreatedAtDesc(String technicianId, Pageable pageable);

    boolean existsByJobId(String jobId);
}
