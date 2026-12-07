package com.npcterre.gymapp.workout;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Una serie: una fila por serie, nunca "40-10/50-8/45-8" en un campo. */
@Entity
@Table(name = "exercise_set")
public class ExerciseSet {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "session_exercise_id")
    private SessionExercise sessionExercise;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    private int position;

    @Enumerated(EnumType.STRING)
    @Column(name = "set_type")
    private SetType setType;

    @Column(name = "weight_kg")
    private BigDecimal weightKg;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    private int reps;

    private BigDecimal rir;

    @Column(name = "raw_input")
    private String rawInput;

    @Column(name = "performed_at")
    private Instant performedAt;

    protected ExerciseSet() {
    }

    ExerciseSet(SessionExercise sessionExercise, int position, Values v) {
        this.id = v.id();
        this.sessionExercise = sessionExercise;
        this.position = position;
        this.setType = v.setType();
        this.weightKg = v.weightKg();
        this.reps = v.reps();
        this.rir = v.rir();
        this.rawInput = v.rawInput();
        this.performedAt = v.performedAt();
    }

    public record Values(UUID id, SetType setType, BigDecimal weightKg, int reps, BigDecimal rir,
                         String rawInput, Instant performedAt) {
    }

    public UUID getId() { return id; }
    public int getPosition() { return position; }
    public SetType getSetType() { return setType; }
    public BigDecimal getWeightKg() { return weightKg; }
    public int getReps() { return reps; }
    public BigDecimal getRir() { return rir; }
    public String getRawInput() { return rawInput; }
    public Instant getPerformedAt() { return performedAt; }
}
