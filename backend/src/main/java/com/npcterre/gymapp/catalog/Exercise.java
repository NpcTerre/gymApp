package com.npcterre.gymapp.catalog;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

/**
 * Ejercicio del catálogo. Movimiento + material = ejercicio distinto:
 * "Press banca con barra" y "Press banca en multipower" son dos filas,
 * porque sus pesos no son comparables.
 */
@Entity
@Table(name = "exercise")
public class Exercise {

    @Id
    private Long id;

    private String name;
    private String equipment;

    @Column(name = "movement_pattern")
    private String movementPattern;

    @Column(name = "load_type")
    private String loadType;

    @Column(name = "is_unilateral")
    private boolean unilateral;

    @Column(name = "owner_id")
    private UUID ownerId;

    /** Calentamiento o prevención (manguito rotador...): no cuenta en volumen, récords ni sugerencias. */
    @Column(name = "is_warmup")
    private boolean warmup;

    @ElementCollection(fetch = jakarta.persistence.FetchType.EAGER)
    @CollectionTable(name = "exercise_muscle", joinColumns = @JoinColumn(name = "exercise_id"))
    private List<MuscleTarget> muscles = new ArrayList<>();

    protected Exercise() {
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getEquipment() { return equipment; }
    public String getMovementPattern() { return movementPattern; }
    public String getLoadType() { return loadType; }
    public boolean isUnilateral() { return unilateral; }
    public UUID getOwnerId() { return ownerId; }
    public boolean isWarmup() { return warmup; }
    public List<MuscleTarget> getMuscles() { return muscles; }

    /** Músculo trabajado y cuánto cuenta una serie para su volumen. */
    @Embeddable
    public record MuscleTarget(
            @Column(name = "muscle_code") String muscleCode,
            String role,
            BigDecimal factor) {
    }
}
