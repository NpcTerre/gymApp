package com.npcterre.gymapp.workout;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkoutSessionRepository extends JpaRepository<WorkoutSession, UUID> {

    Optional<WorkoutSession> findByIdAndUserId(UUID id, UUID userId);

    List<WorkoutSession> findByUserIdAndStartedAtBetweenOrderByStartedAtDesc(UUID userId, Instant from, Instant to);

    Optional<WorkoutSession> findFirstByUserIdOrderByStartedAtDesc(UUID userId);

    Optional<WorkoutSession> findFirstByUserIdAndLabelIgnoreCaseOrderByStartedAtDesc(UUID userId, String label);

    List<WorkoutSession> findByUserIdOrderByStartedAtDesc(UUID userId, Limit limit);

    List<WorkoutSession> findByUserIdAndNotesStartingWith(UUID userId, String prefix);

    List<WorkoutSession> findByUserIdAndIdIn(UUID userId, java.util.Collection<UUID> ids);
}
