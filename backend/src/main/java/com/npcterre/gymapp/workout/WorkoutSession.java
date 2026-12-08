package com.npcterre.gymapp.workout;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Sesión de entrenamiento. Es la raíz del agregado: sus ejercicios y series
 * se guardan y se sustituyen siempre juntos.
 */
@Entity
@Table(name = "workout_session")
public class WorkoutSession {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    private String label;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "session_rpe")
    @JdbcTypeCode(SqlTypes.SMALLINT)
    private Integer sessionRpe;

    private String notes;

    /** Gimnasio donde se hizo (null = sin indicar). Lo pone el servidor al crearla. */
    @Column(name = "gym_id")
    private Long gymId;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @OneToMany(mappedBy = "session", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<SessionExercise> exercises = new ArrayList<>();

    protected WorkoutSession() {
    }

    public WorkoutSession(UUID id, UUID userId, Long gymId) {
        this.id = id;
        this.userId = userId;
        this.gymId = gymId;
    }

    public void update(String label, Instant startedAt, Instant endedAt, Integer sessionRpe, String notes) {
        this.label = label;
        this.startedAt = startedAt;
        this.endedAt = endedAt;
        this.sessionRpe = sessionRpe;
        this.notes = notes;
        this.updatedAt = Instant.now();
    }

    public SessionExercise addExercise(UUID id, long exerciseId, String notes) {
        SessionExercise se = new SessionExercise(id, this, exerciseId, exercises.size(), notes);
        exercises.add(se);
        return se;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getLabel() { return label; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getEndedAt() { return endedAt; }
    public Integer getSessionRpe() { return sessionRpe; }
    public String getNotes() { return notes; }
    public Long getGymId() { return gymId; }
    public Instant getUpdatedAt() { return updatedAt; }
    public List<SessionExercise> getExercises() { return exercises; }
}
