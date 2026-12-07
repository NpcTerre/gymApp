-- =====================================================================
-- V4 · Catálogo ampliado con lo que aparece en unas notas de gimnasio reales
--
-- Al importar meses de notas antiguas salieron ejercicios de máquina y
-- polea que no estaban (pendular, katana, bayesiano, laterales en
-- máquina...) y formas muy habituales de llamar a los que sí estaban
-- ("posterior máquina", "tríceps V", "jalón cerrado supino").
--
-- Sólo se añade vocabulario genérico de gimnasio. Los motes personales
-- ("M2", "la máquina del fondo") no son del catálogo: cada usuario los
-- asigna una vez y se guardan como alias suyos (source = 'aprendido').
-- =====================================================================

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

-- Alias nuevos para un ejercicio que ya existe. Falla si el ejercicio no
-- existe o si el alias ya apunta a otro (índice único), como en V2.
CREATE OR REPLACE FUNCTION pg_temp.add_aliases(p_name text, p_aliases text[])
RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    v_id bigint;
BEGIN
    SELECT id INTO STRICT v_id FROM exercise WHERE name = p_name AND owner_id IS NULL;
    INSERT INTO exercise_alias (exercise_id, alias, source)
    SELECT DISTINCT ON (gym_normalize(a)) v_id, a, 'catalogo' FROM unnest(p_aliases) AS a;
END $$;

-- ------------------------------ Ejercicios nuevos --------------------
SELECT pg_temp.seed_exercise('Press militar en multipower', 'multipower', 'empuje_vertical', 'externa', false,
    'deltoide_anterior', '{triceps,deltoide_lateral}',
    '{press militar multipower,militar multipower,militar multi,multi militar,press militar smith,militar smith}');
SELECT pg_temp.seed_exercise('Press declinado en máquina', 'maquina', 'empuje_horizontal', 'externa', false,
    'pecho', '{triceps}',
    '{press declinado maquina,maquina pecho bajo,pecho bajo maquina,press pecho inferior,pecho inferior maquina}');
SELECT pg_temp.seed_exercise('Press inclinado en máquina', 'maquina', 'empuje_horizontal', 'externa', false,
    'pecho', '{deltoide_anterior,triceps}',
    '{press inclinado maquina,maquina pecho superior,pecho superior maquina,inclinado maquina}');
SELECT pg_temp.seed_exercise('Elevaciones laterales en máquina', 'maquina', 'aislamiento', 'externa', false,
    'deltoide_lateral', '{}',
    '{laterales maquina,lateral maquina,maquina laterales,maquina lateral,elevaciones laterales maquina}');
SELECT pg_temp.seed_exercise('Elevaciones frontales con mancuernas', 'mancuernas', 'aislamiento', 'externa', false,
    'deltoide_anterior', '{}',
    '{elevaciones frontales,frontales,elevacion frontal}');
SELECT pg_temp.seed_exercise('Pájaros en polea', 'polea', 'aislamiento', 'externa', false,
    'deltoide_posterior', '{espalda_alta}',
    '{posterior polea,pajaros polea,cruce inverso polea,deltoide posterior polea}');
SELECT pg_temp.seed_exercise('Curl bayesiano en polea', 'polea', 'aislamiento', 'externa', true,
    'biceps', '{}',
    '{curl bayesiano,bayesiano,bayesian,bayesian curl,curl bayesian}');
SELECT pg_temp.seed_exercise('Curl invertido en polea', 'polea', 'aislamiento', 'externa', false,
    'biceps', '{antebrazo}',
    '{curl invertido,curl prono,curl invertido polea,curl prono polea}');
SELECT pg_temp.seed_exercise('Remo en multipower', 'multipower', 'traccion_horizontal', 'externa', false,
    'dorsal', '{espalda_alta,biceps}',
    '{remo multipower,remo smith,remo supino multipower}');
SELECT pg_temp.seed_exercise('Curl martillo en polea', 'polea', 'aislamiento', 'externa', false,
    'biceps', '{antebrazo}',
    '{martillo polea,martillo cuerda,curl martillo polea,curl martillo cuerda}');
SELECT pg_temp.seed_exercise('Extensión de tríceps katana en polea', 'polea', 'aislamiento', 'externa', false,
    'triceps', '{}',
    '{katana,triceps katana,extension katana,katana extension}');
SELECT pg_temp.seed_exercise('Sentadilla pendular', 'maquina', 'sentadilla', 'externa', false,
    'cuadriceps', '{gluteo}',
    '{pendular,sentadilla pendulo,pendulum squat}');
SELECT pg_temp.seed_exercise('Prensa horizontal', 'maquina', 'sentadilla', 'externa', false,
    'cuadriceps', '{gluteo}',
    '{prensa sentado}');
SELECT pg_temp.seed_exercise('Sentadilla búlgara en multipower', 'multipower', 'zancada', 'externa', true,
    'cuadriceps', '{gluteo}',
    '{bulgara multipower,bulgaras multipower,bulgara multi,bulgaras multi,bulgara smith}');
SELECT pg_temp.seed_exercise('Curl femoral de pie', 'maquina', 'aislamiento', 'externa', true,
    'isquiotibiales', '{}',
    '{femoral de pie,curl femoral de pie}');
SELECT pg_temp.seed_exercise('Elevación de gemelos en prensa', 'maquina', 'aislamiento', 'externa', false,
    'gemelos', '{}',
    '{gemelo prensa,gemelos prensa,gemelo en prensa,gemelos en prensa}');
SELECT pg_temp.seed_exercise('Crunch en máquina', 'maquina', 'core', 'externa', false,
    'abdomen', '{}',
    '{crunch maquina,abdominales maquina,crunches maquina}');

-- ------------------------------ Alias nuevos -------------------------
SELECT pg_temp.add_aliases('Press banca en multipower',
    '{multi plano,multipower plano,press plano smith,press multipower}');
SELECT pg_temp.add_aliases('Press inclinado en multipower',
    '{multi inclinado,multipower inclinado}');
SELECT pg_temp.add_aliases('Press de pecho en máquina',
    '{press plano maquina,maquina pecho,press pecho}');
SELECT pg_temp.add_aliases('Press de hombro en máquina',
    '{militar maquina,hombro militar maquina,hombro maquina}');
SELECT pg_temp.add_aliases('Contractora inversa',
    '{posterior maquina,posterior en maquina,pajaros maquina,deltoide posterior maquina}');
SELECT pg_temp.add_aliases('Elevaciones laterales en polea',
    '{lateral polea,polea lateral,polea laterales,laterales en polea}');
SELECT pg_temp.add_aliases('Jalón al pecho',
    '{jalon abierto,jalon prono,jalon prono abierto}');
SELECT pg_temp.add_aliases('Jalón agarre estrecho',
    '{jalon cerrado,jalon cerrado supino,jalon supino}');
SELECT pg_temp.add_aliases('Pullover en polea',
    '{pull over cuerda,pullover cuerda}');
SELECT pg_temp.add_aliases('Extensión de tríceps en polea',
    '{triceps v,v triceps,triceps barra v,extension triceps v}');
SELECT pg_temp.add_aliases('Extensión de tríceps sobre la cabeza en polea',
    '{triceps por encima,triceps tras nuca,triceps cuerda tras nuca,extension tras nuca}');
SELECT pg_temp.add_aliases('Curl con barra',
    '{biceps barra,barra biceps}');
SELECT pg_temp.add_aliases('Curl predicador en máquina',
    '{biceps maquina,maquina biceps,predicador maquina,biceps maquina predicador}');
SELECT pg_temp.add_aliases('Extensión de cuádriceps',
    '{extensiones,extension,extensiones maquina}');
SELECT pg_temp.add_aliases('Prensa de piernas',
    '{prensa inclinada}');
SELECT pg_temp.add_aliases('Hip thrust con barra',
    '{hip trust}');
SELECT pg_temp.add_aliases('Abductores en máquina',
    '{abductor,maquina abductor}');
SELECT pg_temp.add_aliases('Elevación de gemelos sentado',
    '{soleo sentado,gemelo sentado maquina}');
