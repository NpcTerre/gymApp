-- =====================================================================
-- V7 · Catálogo tras el primer entreno en el gimnasio nuevo
--
--  * Máquinas de discos (plate-loaded: Hammer Strength, Gym80...) como
--    material propio, 'maquina_discos': no se comparan con las máquinas
--    de placas/polea (Technogym...) aunque el movimiento sea el mismo.
--  * Calentamiento del manguito rotador en polea y con banda. Son
--    ejercicios de calentamiento (exercise.is_warmup): se apuntan y se ven
--    en el historial, pero no suman al volumen semanal, ni a los récords,
--    ni generan sugerencias de carga.
--  * Tríceps separado en bilateral / a una mano y con variantes que
--    insisten en la cabeza medial (agarre supino).
--  * Antebrazo, trapecio, pecho en polea, espalda en máquina de discos.
-- =====================================================================

-- ------------------------------ Esquema ------------------------------
ALTER TABLE exercise DROP CONSTRAINT exercise_equipment_check;
ALTER TABLE exercise ADD CONSTRAINT exercise_equipment_check CHECK (equipment IN
    ('barra', 'mancuernas', 'multipower', 'maquina', 'maquina_discos', 'polea',
     'peso_corporal', 'kettlebell', 'barra_z', 'banda', 'otro'));

-- Ejercicio de calentamiento / prevención: no cuenta como trabajo.
ALTER TABLE exercise ADD COLUMN is_warmup boolean NOT NULL DEFAULT false;

-- Músculos que no tienen objetivo de series semanales (no aparecen en el
-- panel de volumen). Hoy sólo el manguito rotador, que se trabaja en
-- calentamiento.
ALTER TABLE muscle ADD COLUMN tracks_volume boolean NOT NULL DEFAULT true;
INSERT INTO muscle (code, name, body_region, tracks_volume) VALUES
    ('manguito_rotador', 'Manguito rotador', 'tren_superior', false);

-- Las series de un ejercicio de calentamiento nunca son efectivas.
-- (Mismas columnas y en el mismo orden que en V3: sólo cambia is_effective.)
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

-- Lleva alias del catálogo de un ejercicio a otro (p. ej. "remo hammer" deja
-- de ser el remo en máquina genérico). Falla si algún alias no estaba en el
-- ejercicio de origen. Los alias aprendidos de cada usuario no se tocan.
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

-- ------------------------- Calentamiento (hombro) --------------------
SELECT pg_temp.seed_exercise('Rotación externa en polea', 'polea', 'aislamiento', 'externa', true,
    'manguito_rotador', '{deltoide_posterior}',
    '{rotacion externa,rotacion externa polea,rotadores,rotadores externos,rotador externo,infraespinoso,infra,redondo menor,redondo}');
SELECT pg_temp.seed_exercise('Rotación interna en polea', 'polea', 'aislamiento', 'externa', true,
    'manguito_rotador', '{}',
    '{rotacion interna,rotacion interna polea,rotadores internos,rotador interno,subescapular}');
SELECT pg_temp.seed_exercise('Rotación externa a 90 grados en polea', 'polea', 'aislamiento', 'externa', true,
    'manguito_rotador', '{deltoide_posterior}',
    '{rotacion externa 90,rotacion externa abduccion,rotacion 90 90,rotadores 90}');
SELECT pg_temp.seed_exercise('Rotación externa con banda', 'banda', 'aislamiento', 'externa', true,
    'manguito_rotador', '{deltoide_posterior}',
    '{rotacion externa banda,rotadores banda,rotadores goma,rotacion externa goma}');

UPDATE exercise SET is_warmup = true
WHERE owner_id IS NULL AND name IN ('Rotación externa en polea', 'Rotación interna en polea',
    'Rotación externa a 90 grados en polea', 'Rotación externa con banda');

-- ------------------------------ Pecho --------------------------------
-- Máquinas de discos frente a las de placas (las de V2/V4 son las de placas).
SELECT pg_temp.seed_exercise('Press de pecho en máquina de discos', 'maquina_discos', 'empuje_horizontal', 'externa', false,
    'pecho', '{triceps,deltoide_anterior}',
    '{press pecho discos,press plano discos,pecho medio discos,press hammer,press plano hammer,press pecho hammer,chest press hammer}');
SELECT pg_temp.seed_exercise('Press inclinado en máquina de discos', 'maquina_discos', 'empuje_horizontal', 'externa', false,
    'pecho', '{deltoide_anterior,triceps}',
    '{press inclinado discos,inclinado discos,pecho superior discos,superior discos,press inclinado hammer,inclinado hammer}');
SELECT pg_temp.seed_exercise('Press declinado en máquina de discos', 'maquina_discos', 'empuje_horizontal', 'externa', false,
    'pecho', '{triceps}',
    '{press declinado discos,declinado discos,pecho bajo discos,pecho inferior discos,declinado hammer}');
SELECT pg_temp.add_aliases('Press de pecho en máquina',
    '{press pecho placas,press plano placas,pecho medio maquina,pecho medio placas,maquina pecho placas}');
SELECT pg_temp.add_aliases('Press inclinado en máquina',
    '{press inclinado placas,inclinado placas,superior maquina,superior placas,pecho superior placas,maquina superior}');
SELECT pg_temp.add_aliases('Press declinado en máquina',
    '{press declinado placas,pecho bajo placas,declinado placas}');

-- Polea: press sentado y cruces según la altura de la polea.
SELECT pg_temp.seed_exercise('Press de pecho sentado en polea', 'polea', 'empuje_horizontal', 'externa', false,
    'pecho', '{triceps,deltoide_anterior}',
    '{press pecho polea,press polea sentado,press sentado polea,pecho medio polea,press plano polea}');
SELECT pg_temp.seed_exercise('Press inclinado sentado en polea', 'polea', 'empuje_horizontal', 'externa', false,
    'pecho', '{deltoide_anterior,triceps}',
    '{press inclinado polea,inclinado polea,pecho superior polea,superior polea,press superior polea}');
SELECT pg_temp.seed_exercise('Cruces en polea sentado', 'polea', 'aislamiento', 'externa', false,
    'pecho', '{}',
    '{cruces sentado,aperturas sentado polea,cruces polea sentado,cruces pecho medio}');
SELECT pg_temp.seed_exercise('Cruces en polea de abajo arriba', 'polea', 'aislamiento', 'externa', false,
    'pecho', '{deltoide_anterior}',
    '{cruces abajo arriba,cruces bajo alto,cruces polea baja,cruces pecho superior,aperturas polea baja}');
SELECT pg_temp.seed_exercise('Cruces en polea de arriba abajo', 'polea', 'aislamiento', 'externa', false,
    'pecho', '{}',
    '{cruces arriba abajo,cruces alto bajo,cruces polea alta,cruces pecho bajo,polea arriba pecho bajo}');

-- ------------------------------ Espalda ------------------------------
SELECT pg_temp.seed_exercise('Remo iso-lateral en máquina de discos', 'maquina_discos', 'traccion_horizontal', 'externa', false,
    'espalda_alta', '{dorsal,biceps}',
    '{remo discos,remo maquina discos,remo hammer strength,remo iso lateral,remo isolateral,remo hammer discos}');
SELECT pg_temp.move_aliases('Remo en máquina', 'Remo iso-lateral en máquina de discos', '{remo hammer}');
SELECT pg_temp.add_aliases('Remo en máquina',
    '{remo maquina placas,remo placas,remo technogym,remo maquina technogym}');
SELECT pg_temp.seed_exercise('Remo bajo en máquina de discos', 'maquina_discos', 'traccion_horizontal', 'externa', false,
    'dorsal', '{espalda_alta,biceps}',
    '{remo bajo discos,remo bajo hammer,low row hammer,remo bajo maquina discos}');
SELECT pg_temp.seed_exercise('Remo alto en máquina de discos', 'maquina_discos', 'traccion_vertical', 'externa', false,
    'dorsal', '{espalda_alta,biceps}',
    '{remo alto discos,remo alto hammer,high row,high row hammer}');
SELECT pg_temp.seed_exercise('Remo en T con apoyo de pecho', 'maquina_discos', 'traccion_horizontal', 'externa', false,
    'espalda_alta', '{dorsal,biceps,deltoide_posterior}',
    '{remo t apoyo,remo t maquina,remo en t con apoyo,remo t pecho apoyado,t bar apoyo}');
SELECT pg_temp.seed_exercise('Jalón en máquina de discos', 'maquina_discos', 'traccion_vertical', 'externa', false,
    'dorsal', '{biceps}',
    '{jalon discos,jalon hammer,jalon maquina discos,pulldown hammer}');
SELECT pg_temp.seed_exercise('Jalón al pecho a una mano en polea', 'polea', 'traccion_vertical', 'externa', true,
    'dorsal', '{biceps}',
    '{jalon unilateral,jalon una mano,jalon unilateral polea}');
SELECT pg_temp.seed_exercise('Remo a una mano en polea', 'polea', 'traccion_horizontal', 'externa', true,
    'dorsal', '{espalda_alta,biceps}',
    '{remo unilateral polea,remo una mano polea,remo polea unilateral}');
SELECT pg_temp.seed_exercise('Pullover en máquina', 'maquina', 'aislamiento', 'externa', false,
    'dorsal', '{}',
    '{pullover maquina,pull over maquina}');

-- ----------------------------- Trapecio ------------------------------
SELECT pg_temp.seed_exercise('Encogimientos con barra', 'barra', 'aislamiento', 'externa', false,
    'espalda_alta', '{}',
    '{encogimientos barra,shrugs barra,trapecio barra}');
SELECT pg_temp.seed_exercise('Encogimientos en multipower', 'multipower', 'aislamiento', 'externa', false,
    'espalda_alta', '{}',
    '{encogimientos multipower,encogimientos smith,trapecio multipower}');
SELECT pg_temp.seed_exercise('Encogimientos en máquina', 'maquina', 'aislamiento', 'externa', false,
    'espalda_alta', '{}',
    '{encogimientos maquina,shrugs maquina,trapecio maquina}');
SELECT pg_temp.seed_exercise('Encogimientos en polea', 'polea', 'aislamiento', 'externa', false,
    'espalda_alta', '{}',
    '{encogimientos polea,shrugs polea,trapecio polea}');
SELECT pg_temp.add_aliases('Encogimientos con mancuernas',
    '{encogimientos mancuernas,trapecio mancuernas,trapecio}');
SELECT pg_temp.seed_exercise('Paseo del granjero', 'mancuernas', 'acarreo', 'externa', false,
    'antebrazo', '{espalda_alta}',
    '{granjero,paseo granjero,farmer walk,farmers walk}');

-- ----------------------------- Antebrazo -----------------------------
SELECT pg_temp.seed_exercise('Curl de muñeca con barra', 'barra', 'aislamiento', 'externa', false,
    'antebrazo', '{}',
    '{curl muneca,curl de muneca,flexion de muneca,wrist curl,antebrazo barra}');
SELECT pg_temp.seed_exercise('Curl de muñeca con mancuerna', 'mancuernas', 'aislamiento', 'externa', true,
    'antebrazo', '{}',
    '{curl muneca mancuerna,flexion muneca mancuerna,antebrazo mancuerna}');
SELECT pg_temp.seed_exercise('Curl de muñeca en polea', 'polea', 'aislamiento', 'externa', false,
    'antebrazo', '{}',
    '{curl muneca polea,antebrazo polea}');
SELECT pg_temp.seed_exercise('Extensión de muñeca con barra', 'barra', 'aislamiento', 'externa', false,
    'antebrazo', '{}',
    '{extension muneca,extension de muneca,curl muneca invertido,reverse wrist curl}');
SELECT pg_temp.seed_exercise('Curl invertido con barra', 'barra_z', 'aislamiento', 'externa', false,
    'antebrazo', '{biceps}',
    '{curl invertido barra,curl prono barra,curl invertido z,curl prono z}');
SELECT pg_temp.seed_exercise('Rodillo de muñeca', 'otro', 'aislamiento', 'externa', false,
    'antebrazo', '{}',
    '{rodillo,rodillo muneca,wrist roller,enrollador}');

-- ------------------------------ Tríceps ------------------------------
-- Bilateral (las de V2/V4 son bilaterales salvo la katana) y a una mano por
-- separado: los kilos de una y otra no se comparan.
UPDATE exercise SET is_unilateral = true
WHERE owner_id IS NULL AND name = 'Extensión de tríceps katana en polea';
SELECT pg_temp.seed_exercise('Extensión de tríceps en polea a una mano', 'polea', 'aislamiento', 'externa', true,
    'triceps', '{}',
    '{triceps unilateral,triceps una mano,triceps uno,extension triceps unilateral,triceps unilateral polea,pushdown unilateral}');
-- Quien ya apuntaba "tríceps unilateral" con un alias propio que llevaba a
-- la extensión bilateral pasa a la de una mano (lo ya apuntado no se mueve).
UPDATE exercise_alias SET exercise_id = (SELECT id FROM exercise
        WHERE owner_id IS NULL AND name = 'Extensión de tríceps en polea a una mano')
WHERE owner_id IS NOT NULL
  AND alias_norm IN ('triceps unilateral', 'triceps uno', 'triceps una mano')
  AND exercise_id = (SELECT id FROM exercise WHERE owner_id IS NULL AND name = 'Extensión de tríceps en polea');
SELECT pg_temp.seed_exercise('Extensión de tríceps en polea agarre supino', 'polea', 'aislamiento', 'externa', false,
    'triceps', '{}',
    '{triceps supino,extension triceps supino,triceps agarre invertido,pushdown supino,triceps cabeza medial,triceps cabeza media}');
SELECT pg_temp.seed_exercise('Extensión de tríceps en polea a una mano agarre supino', 'polea', 'aislamiento', 'externa', true,
    'triceps', '{}',
    '{triceps supino unilateral,triceps unilateral supino,triceps una mano supino,cabeza medial unilateral}');
SELECT pg_temp.seed_exercise('Extensión de tríceps sobre la cabeza en polea a una mano', 'polea', 'aislamiento', 'externa', true,
    'triceps', '{}',
    '{overhead unilateral,triceps overhead unilateral,tras nuca unilateral,triceps por encima unilateral,extension tras nuca una mano}');
SELECT pg_temp.seed_exercise('Patada de tríceps en polea', 'polea', 'aislamiento', 'externa', true,
    'triceps', '{}',
    '{patada triceps,patada triceps polea,kickback triceps,kickback polea}');
SELECT pg_temp.seed_exercise('Extensión de tríceps con mancuerna sobre la cabeza', 'mancuernas', 'aislamiento', 'externa', false,
    'triceps', '{}',
    '{extension triceps mancuerna,triceps mancuerna,overhead mancuerna,copa triceps}');
SELECT pg_temp.seed_exercise('Extensión de tríceps en máquina', 'maquina', 'aislamiento', 'externa', false,
    'triceps', '{}',
    '{triceps maquina,extension triceps maquina,maquina triceps}');
SELECT pg_temp.seed_exercise('Fondos en máquina', 'maquina', 'empuje_vertical', 'externa', false,
    'triceps', '{pecho,deltoide_anterior}',
    '{fondos maquina,dips maquina,fondos sentado}');

-- ------------------------------ Hombro -------------------------------
SELECT pg_temp.seed_exercise('Press de hombro en máquina de discos', 'maquina_discos', 'empuje_vertical', 'externa', false,
    'deltoide_anterior', '{deltoide_lateral,triceps}',
    '{press hombro discos,press militar discos,press hombro hammer,press militar hammer}');

-- ------------------------------ Pierna -------------------------------
SELECT pg_temp.seed_exercise('Hip thrust en máquina', 'maquina', 'bisagra_cadera', 'externa', false,
    'gluteo', '{isquiotibiales}',
    '{hip thrust maquina,gluteo maquina,maquina gluteo}');
SELECT pg_temp.seed_exercise('Patada de glúteo en polea', 'polea', 'aislamiento', 'externa', true,
    'gluteo', '{}',
    '{patada gluteo,patada gluteo polea,kickback gluteo}');
SELECT pg_temp.seed_exercise('Sentadilla con cinturón', 'maquina_discos', 'sentadilla', 'externa', false,
    'cuadriceps', '{gluteo}',
    '{belt squat,sentadilla cinturon,sentadilla belt}');

-- ------------------------------- Core --------------------------------
SELECT pg_temp.seed_exercise('Pallof press en polea', 'polea', 'core', 'externa', true,
    'abdomen', '{}',
    '{pallof,pallof press,antirrotacion polea}');
