-- =====================================================================
-- V10 · Jalón al pecho por tipo de agarre y curl predicador de discos
--
--  * "Jalón al pecho" pasa a llamarse "Jalón al pecho agarre prono" (el
--    nombre antiguo se queda como alias, así que lo ya apuntado y lo que
--    se escriba como antes sigue llegando al mismo ejercicio) y se añaden
--    las variantes con agarre neutro y supino. Cada agarre lleva su propio
--    historial, récords y sugerencias de carga.
--  * "jalon neutro" y "jalon supino" dejan de ser el jalón con agarre
--    estrecho (triángulo) y pasan a sus variantes nuevas.
--  * Curl predicador en máquina de discos (plate-loaded), separado del de
--    máquina de placas como el resto de máquinas de discos (V7).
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

CREATE OR REPLACE FUNCTION pg_temp.move_aliases(p_from text, p_to text, p_aliases text[])
RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    v_from bigint;
    v_to   bigint;
    v_n    int;
BEGIN
    SELECT id INTO STRICT v_from FROM exercise WHERE name = p_from AND owner_id IS NULL;
    SELECT id INTO STRICT v_to   FROM exercise WHERE name = p_to   AND owner_id IS NULL;
    UPDATE exercise_alias SET exercise_id = v_to
    WHERE owner_id IS NULL AND exercise_id = v_from
      AND alias_norm IN (SELECT gym_normalize(a) FROM unnest(p_aliases) AS a);
    GET DIAGNOSTICS v_n = ROW_COUNT;
    IF v_n <> cardinality(p_aliases) THEN
        RAISE EXCEPTION 'move_aliases: % de % alias encontrados en %', v_n, cardinality(p_aliases), p_from;
    END IF;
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

-- ---------------------------- Jalón al pecho -------------------------
SELECT pg_temp.rename_exercise('Jalón al pecho', 'Jalón al pecho agarre prono');
SELECT pg_temp.add_aliases('Jalón al pecho agarre prono',
    '{jalon agarre prono,jalon pecho prono,jalon al pecho prono,jalon pronado}');

SELECT pg_temp.seed_exercise('Jalón al pecho agarre neutro', 'polea', 'traccion_vertical', 'externa', false,
    'dorsal', '{biceps}',
    '{jalon agarre neutro,jalon pecho neutro,jalon al pecho neutro,jalon paralelo,jalon agarre paralelo,jalon barra neutra}');
SELECT pg_temp.move_aliases('Jalón agarre estrecho', 'Jalón al pecho agarre neutro', '{jalon neutro}');

SELECT pg_temp.seed_exercise('Jalón al pecho agarre supino', 'polea', 'traccion_vertical', 'externa', false,
    'dorsal', '{biceps}',
    '{jalon agarre supino,jalon pecho supino,jalon al pecho supino,jalon supinado,jalon invertido,jalon agarre invertido}');
SELECT pg_temp.move_aliases('Jalón agarre estrecho', 'Jalón al pecho agarre supino', '{jalon supino,jalon cerrado supino}');

-- ------------------------------- Bíceps ------------------------------
SELECT pg_temp.seed_exercise('Curl predicador en máquina de discos', 'maquina_discos', 'aislamiento', 'externa', false,
    'biceps', '{}',
    '{predicador discos,curl predicador discos,curl predicador maquina discos,curl scott discos,predicador hammer,curl predicador hammer,biceps discos,biceps maquina discos}');
