-- =====================================================================
-- V8 · Gimnasio de cada sesión
--
-- Una barra o una mancuerna pesan lo mismo en cualquier gimnasio; una
-- polea, una máquina o un multipower no (poleas con distinta desmultipli-
-- cación, máquinas de otra marca, barras guiadas de distinto peso). Por eso
-- cada sesión puede guardar en qué gimnasio se hizo y, en esos materiales,
-- las sugerencias de carga y los récords sólo miran las sesiones del
-- gimnasio actual. El historial no se borra ni se mueve: sigue en las
-- gráficas de progreso.
--
-- Sesiones sin gimnasio (todo lo anterior a esta migración) = "gimnasio
-- anterior / sin indicar".
-- =====================================================================

CREATE TABLE gym (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     uuid NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    name        text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 80),
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_gym_user_name ON gym (user_id, gym_normalize(name));

ALTER TABLE workout_session ADD COLUMN gym_id bigint REFERENCES gym (id) ON DELETE SET NULL;
CREATE INDEX ix_session_gym ON workout_session (gym_id) WHERE gym_id IS NOT NULL;

-- Gimnasio actual: las sesiones nuevas se guardan en él.
ALTER TABLE training_settings ADD COLUMN current_gym_id bigint REFERENCES gym (id) ON DELETE SET NULL;

-- Materiales cuyos kilos dependen del gimnasio.
CREATE FUNCTION gym_dependent_equipment(equipment text)
RETURNS boolean LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT
AS $$ SELECT equipment IN ('maquina', 'maquina_discos', 'polea', 'multipower') $$;

-- Dos columnas nuevas al final (las vistas sólo admiten añadir columnas):
--  * gym_id: gimnasio de la sesión.
--  * comparable_here: la serie sirve como referencia de carga en el
--    gimnasio actual del usuario (material independiente del gimnasio, o
--    misma sede, o el usuario no ha indicado ningún gimnasio).
CREATE OR REPLACE VIEW v_set_metrics AS
SELECT
    s.id                                   AS set_id,
    ws.user_id,
    ws.id                                  AS session_id,
    ws.started_at,
    (ws.started_at AT TIME ZONE u.timezone)::date AS local_day,
    se.exercise_id,
    e.load_type,
    s.position,
    s.set_type,
    s.set_type <> 'calentamiento' AND NOT e.is_warmup AS is_effective,
    s.weight_kg,
    s.reps,
    s.rir,
    load.effective_load_kg,
    load.effective_load_kg * s.reps        AS volume_kg,
    CASE
        WHEN s.reps = 1  THEN load.effective_load_kg
        WHEN s.reps <= 12 THEN round(load.effective_load_kg * (1 + s.reps / 30.0), 1)
    END                                    AS e1rm_kg,
    ws.gym_id,
    (ts.current_gym_id IS NULL
        OR NOT gym_dependent_equipment(e.equipment)
        OR ws.gym_id = ts.current_gym_id)  AS comparable_here
FROM exercise_set s
JOIN session_exercise se ON se.id = s.session_exercise_id
JOIN workout_session  ws ON ws.id = se.session_id
JOIN app_user         u  ON u.id  = ws.user_id
JOIN exercise         e  ON e.id  = se.exercise_id
LEFT JOIN training_settings ts ON ts.user_id = ws.user_id
LEFT JOIN LATERAL (
    SELECT bm.weight_kg
    FROM body_measurement bm
    WHERE bm.user_id = ws.user_id
      AND bm.weight_kg IS NOT NULL
      AND bm.measured_on <= (ws.started_at AT TIME ZONE u.timezone)::date
    ORDER BY bm.measured_on DESC
    LIMIT 1
) bw ON e.load_type <> 'externa'
CROSS JOIN LATERAL (
    SELECT CASE e.load_type
               WHEN 'externa'           THEN s.weight_kg
               WHEN 'corporal_lastre'   THEN bw.weight_kg + s.weight_kg
               WHEN 'corporal_asistida' THEN greatest(bw.weight_kg - s.weight_kg, 0)
           END AS effective_load_kg
) load;

CREATE OR REPLACE VIEW v_exercise_progression AS
SELECT
    user_id,
    exercise_id,
    session_id,
    min(started_at)                                       AS started_at,
    min(local_day)                                        AS local_day,
    max(e1rm_kg)       FILTER (WHERE is_effective)        AS best_e1rm_kg,
    max(weight_kg)     FILTER (WHERE is_effective)        AS top_weight_kg,
    sum(volume_kg)     FILTER (WHERE is_effective)        AS volume_kg,
    count(*)           FILTER (WHERE is_effective)        AS effective_sets,
    sum(reps)          FILTER (WHERE is_effective)        AS total_reps,
    min(gym_id)                                           AS gym_id,
    bool_and(comparable_here)                             AS comparable_here
FROM v_set_metrics
GROUP BY user_id, exercise_id, session_id;
