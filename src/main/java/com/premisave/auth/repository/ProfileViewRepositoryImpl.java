package com.premisave.auth.repository;

import com.premisave.auth.entity.ProfileView;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ProfileViewRepositoryImpl implements ProfileViewRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public int countUniqueViewers(String targetId) {
        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("target").is(new ObjectId(targetId))),
                Aggregation.group("$viewer"),
                Aggregation.count().as("uniqueCount")
        );

        AggregationResults<Document> results = mongoTemplate.aggregate(
                aggregation, ProfileView.class, Document.class);

        return results.getMappedResults().size();
    }

    @Override
    public void deleteAllInvolving(String userId) {
        if (!ObjectId.isValid(userId)) {
            return;
        }
        ObjectId id = new ObjectId(userId);
        Query query = new Query(new Criteria().orOperator(
                Criteria.where("viewer").is(id),
                Criteria.where("target").is(id)));
        mongoTemplate.remove(query, ProfileView.class);
    }
}