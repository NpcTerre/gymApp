-- =====================================================================
-- V6 · Objetivos de entrenamiento
--
-- Lo que hace falta para comparar el volumen con un objetivo y sugerir
-- cargas. Los valores por defecto (rangos de series y de repeticiones de
-- cada objetivo) viven en el código (TrainingGoal.java), no aquí: así se
-- pueden ajustar sin migración. Estas tablas sólo guardan lo que el
-- usuario elige o personaliza.
--
-- (V5 queda para las medidas corporales, que van en otra rama.)
-- =====================================================================

-- Objetivo general: decide el rango de series semanales por músculo y el
-- rango de repeticiones por defecto de la doble progresión.
CREATE TABLE training_settings (
    user_id     uuid PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    goal        text NOT NULL DEFAULT 'hipertrofia'
                CHECK (goal IN ('fuerza', 'hipertrofia', 'mantenimiento')),
    -- Zonas delicadas (lesión o molestias): al volver tras un parón, los
    -- ejercicios que las cargan se retoman con más margen.
    careful_areas  text[] NOT NULL DEFAULT '{}'
                CHECK (careful_areas <@ ARRAY['hombro', 'rodilla', 'lumbar', 'codo']),
    updated_at  timestamptz NOT NULL DEFAULT now()
);

-- Objetivo de series efectivas por semana para un músculo concreto, si no
-- vale el del objetivo general (p. ej. más volumen de hombro lateral).
CREATE TABLE muscle_volume_target (
    user_id      uuid NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    muscle_code  text NOT NULL REFERENCES muscle (code),
    min_sets     numeric(4, 1) NOT NULL CHECK (min_sets >= 0),
    max_sets     numeric(4, 1) NOT NULL CHECK (max_sets <= 60),
    PRIMARY KEY (user_id, muscle_code),
    CHECK (min_sets <= max_sets)
);

-- Rango de repeticiones e incremento de un ejercicio para la doble
-- progresión, si no valen los de su tipo (básico / aislamiento) y material.
CREATE TABLE exercise_rep_range (
    user_id       uuid   NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    exercise_id   bigint NOT NULL REFERENCES exercise (id) ON DELETE CASCADE,
    rep_min       smallint NOT NULL CHECK (rep_min >= 1),
    rep_max       smallint NOT NULL CHECK (rep_max <= 30),
    increment_kg  numeric(4, 2) CHECK (increment_kg > 0 AND increment_kg <= 20),  -- NULL = el del material
    PRIMARY KEY (user_id, exercise_id),
    CHECK (rep_min <= rep_max)
);
