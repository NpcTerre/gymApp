-- =====================================================================
-- V3 · Vistas de métricas
--
-- Las métricas se calculan en SQL a partir de las series: no se guardan
-- valores derivados que puedan quedar desincronizados.
-- =====================================================================

-- Una fila por serie con todo lo necesario para analizar.
--  * effective_load_kg: carga real movida. En ejercicios con peso corporal
--    se usa el último peso corporal registrado antes de la sesión
--    (dominadas con 10 kg de lastre pesando 75 kg = 85 kg).
--  * e1rm_kg: 1RM estimado con la fórmula de Epley, peso × (1 + reps/30).
--    Con 1 repetición es el propio peso. Por encima de 12 repeticiones la
--    estimación pierde fiabilidad y se deja a NULL.
CREATE VIEW v_set_metrics AS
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
    s.set_type <> 'calentamiento'          AS is_effective,
    s.weight_kg,
    s.reps,
    s.rir,
    load.effective_load_kg,
    load.effective_load_kg * s.reps        AS volume_kg,
    CASE
        WHEN s.reps = 1  THEN load.effective_load_kg
        WHEN s.reps <= 12 THEN round(load.effective_load_kg * (1 + s.reps / 30.0), 1)
    END                                    AS e1rm_kg
FROM exercise_set s
JOIN session_exercise se ON se.id = s.session_exercise_id
JOIN workout_session  ws ON ws.id = se.session_id
JOIN app_user         u  ON u.id  = ws.user_id
JOIN exercise         e  ON e.id  = se.exercise_id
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

-- Resumen por ejercicio y sesión: alimenta la gráfica de progresión.
CREATE VIEW v_exercise_progression AS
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
    sum(reps)          FILTER (WHERE is_effective)        AS total_reps
FROM v_set_metrics
GROUP BY user_id, exercise_id, session_id;

-- Series efectivas por músculo y semana (lunes a domingo, hora local).
-- Una serie cuenta 1 para el músculo primario y su factor (0,5) para los
-- secundarios: un press banca suma 1 a pecho y 0,5 a tríceps.
CREATE VIEW v_weekly_muscle_volume AS
SELECT
    m.user_id,
    date_trunc('week', m.local_day)::date                AS week_start,
    em.muscle_code,
    sum(em.factor)                                       AS effective_sets,
    sum(em.factor) FILTER (WHERE em.role = 'primario')   AS direct_sets,
    round(sum(m.volume_kg * em.factor), 1)               AS volume_kg
FROM v_set_metrics m
JOIN exercise_muscle em ON em.exercise_id = m.exercise_id
WHERE m.is_effective
GROUP BY m.user_id, date_trunc('week', m.local_day), em.muscle_code;
