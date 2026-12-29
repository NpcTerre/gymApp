-- =====================================================================
-- V11 · Extensión de cuádriceps por máquina, curl nórdico y asistidos
--
--  * "Extensión de cuádriceps" (máquina de placas) pasa a llamarse
--    "Extensión de cuádriceps en máquina"; el nombre antiguo sigue siendo un
--    alias, así que lo ya apuntado no cambia de ejercicio. Se añaden la de
--    discos y la de polea, cada una con su historial.
--  * Curl nórdico asistido: el peso apuntado es ayuda, como en las dominadas
--    asistidas (0 = sin asistencia).
--  * "Sentadilla con cinturón" ya existía (V7): más formas de encontrarla.
--  * En los ejercicios asistidos, el peso de referencia de una sesión es el
--    de MENOS asistencia, no el mayor.
-- =====================================================================

-- ------------------------------ Helpers ------------------------------
CREATE OR REPLACE FUNCTION pg_temp.seed_exercise(
    p_name text, p_equipment text, p_pattern text, p_load text, p_unilateral boolean,
    p_primary text, p_secondary text[], p_aliases text[])
RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    v_id bigint;
BEGIN
    INSERT INTO exercise (name, equipment, movement_pattern, load_type, is_unilateral)
    VALUES (p_name, p_equipment, p_pattern, p_load, p_unilateral)
    RETURNING id INTO v_id;

    INSERT INTO exercise_muscle (exercise_id, muscle_code, role, factor)
    VALUES (v_id, p_primary, 'primario', 1.0);

    INSERT INTO exercise_muscle (exercise_id, muscle_code, role, factor)
    SELECT v_id, m, 'secundario', 0.5 FROM unnest(p_secondary) AS m;

    INSERT INTO exercise_alias (exercise_id, alias, source)
    SELECT DISTINCT ON (gym_normalize(a)) v_id, a, 'catalogo'
    FROM unnest(array_prepend(p_name, p_aliases)) AS a;
END $$;

CREATE OR REPLACE FUNCTION pg_temp.add_aliases(p_name text, p_aliases text[])
RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    v_id bigint;
BEGIN
    SELECT id INTO STRICT v_id FROM exercise WHERE name = p_name AND owner_id IS NULL;
    INSERT INTO exercise_alias (exercise_id, alias, source)
    SELECT DISTINCT ON (gym_normalize(a)) v_id, a, 'catalogo' FROM unnest(p_aliases) AS a;
END $$;

-- Cambia el nombre de un ejercicio del catálogo. El nombre antiguo ya es un
-- alias (seed_exercise lo añade), así que se sigue encontrando; el nuevo se
-- añade como alias para que la búsqueda exacta por nombre funcione.
CREATE OR REPLACE FUNCTION pg_temp.rename_exercise(p_old text, p_new text)
RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    v_id bigint;
BEGIN
    SELECT id INTO STRICT v_id FROM exercise WHERE name = p_old AND owner_id IS NULL;
    UPDATE exercise SET name = p_new WHERE id = v_id;
    INSERT INTO exercise_alias (exercise_id, alias, source) VALUES (v_id, p_new, 'catalogo');
END $$;

-- ------------------------------ Pierna -------------------------------
SELECT pg_temp.rename_exercise('Extensión de cuádriceps', 'Extensión de cuádriceps en máquina');
SELECT pg_temp.seed_exercise('Extensión de cuádriceps en máquina de discos', 'maquina_discos', 'aislamiento', 'externa', false,
    'cuadriceps', '{}',
    '{extension cuadriceps discos,extensiones cuadriceps discos,extension de cuadriceps en discos,extensiones discos,cuadriceps discos,cuadriceps maquina discos,leg extension discos,extension cuadriceps hammer}');
SELECT pg_temp.seed_exercise('Extensión de cuádriceps en polea', 'polea', 'aislamiento', 'externa', false,
    'cuadriceps', '{}',
    '{extension cuadriceps polea,extensiones cuadriceps polea,cuadriceps polea,leg extension polea}');

SELECT pg_temp.seed_exercise('Curl nórdico', 'maquina', 'aislamiento', 'corporal_asistida', false,
    'isquiotibiales', '{}',
    '{nordico,nordicos,curl nordico asistido,nordico asistido,curl nordico maquina,femoral nordico,curl femoral nordico,nordic curl,nordic hamstring curl}');

SELECT pg_temp.add_aliases('Sentadilla con cinturón',
    '{cinturon,maquina cinturon,maquina de sentadilla con cinturon,sentadilla maquina cinturon,sentadilla profunda cinturon,sentadilla profunda maquina,hip belt squat}');

-- ------------------------------ Métricas -----------------------------
CREATE OR REPLACE VIEW v_exercise_progression AS
SELECT
    user_id,
    exercise_id,
    session_id,
    min(started_at)                                       AS started_at,
    min(local_day)                                        AS local_day,
    max(e1rm_kg)       FILTER (WHERE is_effective)        AS best_e1rm_kg,
    CASE WHEN bool_or(load_type = 'corporal_asistida')
         THEN min(weight_kg) FILTER (WHERE is_effective)
         ELSE max(weight_kg) FILTER (WHERE is_effective)
    END                                                   AS top_weight_kg,
    sum(volume_kg)     FILTER (WHERE is_effective)        AS volume_kg,
    count(*)           FILTER (WHERE is_effective)        AS effective_sets,
    sum(reps)          FILTER (WHERE is_effective)        AS total_reps,
    min(gym_id)                                           AS gym_id,
    bool_and(comparable_here)                             AS comparable_here
FROM v_set_metrics
GROUP BY user_id, exercise_id, session_id;
