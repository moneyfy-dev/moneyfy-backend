package com.referidos.app.segurosref.repositories;

import org.springframework.data.mongodb.repository.MongoRepository;
import com.referidos.app.segurosref.models.BciProposalAttempt;

public interface BciProposalAttemptRepository extends MongoRepository<BciProposalAttempt, String> { }
