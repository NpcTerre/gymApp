package com.npcterre.gymapp.workout;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Un ejercicio dentro de una sesión, con su orden y sus series. */
@Entity
@Table(name = "session_exercise")
public class SessionExercise {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "session_id")
    private WorkoutSession session;

    @Column(name = "exercise_id", nullable = false)
    private long exerciseId;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    private int position;

    private String notes;

    @OneToMany(mappedBy = "sessionExercise", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<ExerciseSet> sets = new ArrayList<>();

    protected SessionExercise() {
    }

    SessionExercise(UUID id, WorkoutSession session, long exerciseId, int position, String notes) {
        this.id = id;
        this.session = session;
        this.exerciseId = exerciseId;
        this.position = position;
        this.notes = notes;
    }

    public ExerciseSet addSet(ExerciseSet.Values values) {
        ExerciseSet set = new ExerciseSet(this, sets.size(), values);
        sets.add(set);
        return set;
    }

    public UUID getId() { return id; }
    public long getExerciseId() { return exerciseId; }
    public int getPosition() { return position; }
    public String getNotes() { return notes; }
    public List<ExerciseSet> getSets() { return sets; }
}
