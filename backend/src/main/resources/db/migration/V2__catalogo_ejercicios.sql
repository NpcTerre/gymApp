-- =====================================================================
-- V2 · Catálogo inicial: músculos, ejercicios y alias en español
--
-- Cada ejercicio se declara en una línea con un helper temporal:
--   nombre canónico, material, patrón, tipo de carga, unilateral,
--   músculo primario, músculos secundarios, alias
-- El nombre canónico también se registra como alias. Si dos ejercicios
-- comparten un alias, la migración falla (índice único), que es lo que
-- queremos: un alias ambiguo no debe colarse en el catálogo.
-- =====================================================================

INSERT INTO muscle (code, name, body_region) VALUES
    ('pecho',              'Pecho',              'tren_superior'),
    ('dorsal',             'Dorsal ancho',       'tren_superior'),
    ('espalda_alta',       'Trapecio y romboides','tren_superior'),
    ('deltoide_anterior',  'Deltoides anterior', 'tren_superior'),
    ('deltoide_lateral',   'Deltoides lateral',  'tren_superior'),
    ('deltoide_posterior', 'Deltoides posterior','tren_superior'),
    ('biceps',             'Bíceps',             'tren_superior'),
    ('triceps',            'Tríceps',            'tren_superior'),
    ('antebrazo',          'Antebrazo',          'tren_superior'),
    ('cuadriceps',         'Cuádriceps',         'tren_inferior'),
    ('isquiotibiales',     'Isquiotibiales',     'tren_inferior'),
    ('gluteo',             'Glúteo',             'tren_inferior'),
    ('aductores',          'Aductores',          'tren_inferior'),
    ('gemelos',            'Gemelos',            'tren_inferior'),
    ('abdomen',            'Abdomen',            'core'),
    ('lumbar',             'Lumbar',             'core');

CREATE FUNCTION pg_temp.seed_exercise(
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

-- ------------------------------ Pecho --------------------------------
SELECT pg_temp.seed_exercise('Press banca con barra', 'barra', 'empuje_horizontal', 'externa', false,
    'pecho', '{triceps,deltoide_anterior}',
    '{press banca,banca,press plano,press plano libre,press plano barra,press de banca,bench,bench press}');
SELECT pg_temp.seed_exercise('Press banca con mancuernas', 'mancuernas', 'empuje_horizontal', 'externa', false,
    'pecho', '{triceps,deltoide_anterior}',
    '{press plano mancuernas,press banca mancuernas,press mancuernas,banca mancuernas}');
SELECT pg_temp.seed_exercise('Press banca en multipower', 'multipower', 'empuje_horizontal', 'externa', false,
    'pecho', '{triceps,deltoide_anterior}',
    '{press plano multipower,press banca multipower,press banca smith,banca multipower}');
SELECT pg_temp.seed_exercise('Press inclinado con barra', 'barra', 'empuje_horizontal', 'externa', false,
    'pecho', '{deltoide_anterior,triceps}',
    '{press inclinado,press inclinado libre,press inclinado barra,inclinado barra}');
SELECT pg_temp.seed_exercise('Press inclinado con mancuernas', 'mancuernas', 'empuje_horizontal', 'externa', false,
    'pecho', '{deltoide_anterior,triceps}',
    '{press inclinado mancuernas,inclinado mancuernas}');
SELECT pg_temp.seed_exercise('Press inclinado en multipower', 'multipower', 'empuje_horizontal', 'externa', false,
    'pecho', '{deltoide_anterior,triceps}',
    '{press inclinado multipower,inclinado multipower,inclinado smith}');
SELECT pg_temp.seed_exercise('Press declinado con barra', 'barra', 'empuje_horizontal', 'externa', false,
    'pecho', '{triceps}',
    '{press declinado,declinado}');
SELECT pg_temp.seed_exercise('Press de pecho en máquina', 'maquina', 'empuje_horizontal', 'externa', false,
    'pecho', '{triceps,deltoide_anterior}',
    '{press maquina,press pecho maquina,chest press}');
SELECT pg_temp.seed_exercise('Aperturas con mancuernas', 'mancuernas', 'aislamiento', 'externa', false,
    'pecho', '{}',
    '{aperturas,aperturas mancuernas,flyes}');
SELECT pg_temp.seed_exercise('Cruces en polea', 'polea', 'aislamiento', 'externa', false,
    'pecho', '{}',
    '{cruces,cruce de poleas,cruces polea,crossover,aperturas polea}');
SELECT pg_temp.seed_exercise('Contractora', 'maquina', 'aislamiento', 'externa', false,
    'pecho', '{}',
    '{pec deck,peck deck,mariposa}');
SELECT pg_temp.seed_exercise('Fondos en paralelas', 'peso_corporal', 'empuje_vertical', 'corporal_lastre', false,
    'pecho', '{triceps,deltoide_anterior}',
    '{fondos,fondos paralelas,dips}');
SELECT pg_temp.seed_exercise('Flexiones', 'peso_corporal', 'empuje_horizontal', 'corporal_lastre', false,
    'pecho', '{triceps,deltoide_anterior}',
    '{push ups,pushups}');

-- ------------------------------ Espalda ------------------------------
SELECT pg_temp.seed_exercise('Dominadas', 'peso_corporal', 'traccion_vertical', 'corporal_lastre', false,
    'dorsal', '{biceps,espalda_alta}',
    '{dominadas pronas,dominada,pull ups,pullups}');
SELECT pg_temp.seed_exercise('Dominadas supinas', 'peso_corporal', 'traccion_vertical', 'corporal_lastre', false,
    'dorsal', '{biceps}',
    '{dominadas supino,chin ups,chinups}');
SELECT pg_temp.seed_exercise('Dominadas asistidas', 'maquina', 'traccion_vertical', 'corporal_asistida', false,
    'dorsal', '{biceps}',
    '{dominadas maquina,dominadas con asistencia}');
SELECT pg_temp.seed_exercise('Jalón al pecho', 'polea', 'traccion_vertical', 'externa', false,
    'dorsal', '{biceps}',
    '{jalon,jalon pecho,polea alta,lat pulldown}');
SELECT pg_temp.seed_exercise('Jalón agarre estrecho', 'polea', 'traccion_vertical', 'externa', false,
    'dorsal', '{biceps}',
    '{jalon estrecho,jalon triangulo,jalon neutro}');
SELECT pg_temp.seed_exercise('Remo con barra', 'barra', 'traccion_horizontal', 'externa', false,
    'dorsal', '{espalda_alta,biceps,deltoide_posterior}',
    '{remo barra,remo pendlay}');
SELECT pg_temp.seed_exercise('Remo con mancuerna', 'mancuernas', 'traccion_horizontal', 'externa', true,
    'dorsal', '{espalda_alta,biceps}',
    '{remo mancuerna,remo unilateral}');
SELECT pg_temp.seed_exercise('Remo en polea baja', 'polea', 'traccion_horizontal', 'externa', false,
    'dorsal', '{espalda_alta,biceps}',
    '{remo polea,remo gironda,remo sentado,polea baja}');
SELECT pg_temp.seed_exercise('Remo en máquina', 'maquina', 'traccion_horizontal', 'externa', false,
    'espalda_alta', '{dorsal,biceps}',
    '{remo maquina,remo hammer}');
SELECT pg_temp.seed_exercise('Remo en barra T', 'barra', 'traccion_horizontal', 'externa', false,
    'espalda_alta', '{dorsal,biceps}',
    '{remo t,remo en t,t bar}');
SELECT pg_temp.seed_exercise('Pullover en polea', 'polea', 'aislamiento', 'externa', false,
    'dorsal', '{}',
    '{pullover,pull over,pullover polea}');
SELECT pg_temp.seed_exercise('Face pull', 'polea', 'traccion_horizontal', 'externa', false,
    'deltoide_posterior', '{espalda_alta}',
    '{facepull,jalon a la cara}');
SELECT pg_temp.seed_exercise('Encogimientos con mancuernas', 'mancuernas', 'aislamiento', 'externa', false,
    'espalda_alta', '{}',
    '{encogimientos,shrugs}');
SELECT pg_temp.seed_exercise('Hiperextensiones', 'peso_corporal', 'bisagra_cadera', 'corporal_lastre', false,
    'lumbar', '{gluteo,isquiotibiales}',
    '{hiperextension,extensiones lumbares,banco lumbar}');

-- ------------------------------ Hombro -------------------------------
SELECT pg_temp.seed_exercise('Press militar con barra', 'barra', 'empuje_vertical', 'externa', false,
    'deltoide_anterior', '{deltoide_lateral,triceps}',
    '{press militar,militar,ohp,press hombro barra}');
SELECT pg_temp.seed_exercise('Press de hombro con mancuernas', 'mancuernas', 'empuje_vertical', 'externa', false,
    'deltoide_anterior', '{deltoide_lateral,triceps}',
    '{press hombro mancuernas,press militar mancuernas,press hombro}');
SELECT pg_temp.seed_exercise('Press de hombro en máquina', 'maquina', 'empuje_vertical', 'externa', false,
    'deltoide_anterior', '{deltoide_lateral,triceps}',
    '{press hombro maquina,press militar maquina}');
SELECT pg_temp.seed_exercise('Elevaciones laterales con mancuernas', 'mancuernas', 'aislamiento', 'externa', false,
    'deltoide_lateral', '{}',
    '{elevaciones laterales,laterales,vuelos laterales,laterales mancuernas}');
SELECT pg_temp.seed_exercise('Elevaciones laterales en polea', 'polea', 'aislamiento', 'externa', true,
    'deltoide_lateral', '{}',
    '{laterales polea,elevacion lateral polea}');
SELECT pg_temp.seed_exercise('Pájaros con mancuernas', 'mancuernas', 'aislamiento', 'externa', false,
    'deltoide_posterior', '{espalda_alta}',
    '{pajaros,pajaro,vuelos posteriores,reverse fly}');
SELECT pg_temp.seed_exercise('Contractora inversa', 'maquina', 'aislamiento', 'externa', false,
    'deltoide_posterior', '{espalda_alta}',
    '{pec deck inverso,reverse pec deck}');

-- ------------------------------ Brazos -------------------------------
SELECT pg_temp.seed_exercise('Curl con barra', 'barra', 'aislamiento', 'externa', false,
    'biceps', '{antebrazo}',
    '{curl barra,curl biceps barra}');
SELECT pg_temp.seed_exercise('Curl con barra Z', 'barra_z', 'aislamiento', 'externa', false,
    'biceps', '{antebrazo}',
    '{curl barra z,curl z}');
SELECT pg_temp.seed_exercise('Curl con mancuernas', 'mancuernas', 'aislamiento', 'externa', false,
    'biceps', '{antebrazo}',
    '{curl mancuernas,curl biceps,curl alterno}');
SELECT pg_temp.seed_exercise('Curl martillo', 'mancuernas', 'aislamiento', 'externa', false,
    'biceps', '{antebrazo}',
    '{martillo,hammer curl}');
SELECT pg_temp.seed_exercise('Curl en polea', 'polea', 'aislamiento', 'externa', false,
    'biceps', '{}',
    '{curl polea}');
SELECT pg_temp.seed_exercise('Curl predicador en máquina', 'maquina', 'aislamiento', 'externa', false,
    'biceps', '{}',
    '{curl predicador,curl scott,banco scott}');
SELECT pg_temp.seed_exercise('Extensión de tríceps en polea', 'polea', 'aislamiento', 'externa', false,
    'triceps', '{}',
    '{extension triceps polea,triceps polea,pushdown,jalon triceps,triceps cuerda}');
SELECT pg_temp.seed_exercise('Extensión de tríceps sobre la cabeza en polea', 'polea', 'aislamiento', 'externa', false,
    'triceps', '{}',
    '{extension overhead,triceps overhead,extension trasnuca polea}');
SELECT pg_temp.seed_exercise('Press francés', 'barra_z', 'aislamiento', 'externa', false,
    'triceps', '{}',
    '{frances,rompecraneos,skull crusher}');
SELECT pg_temp.seed_exercise('Press banca agarre cerrado', 'barra', 'empuje_horizontal', 'externa', false,
    'triceps', '{pecho,deltoide_anterior}',
    '{press cerrado,press agarre cerrado,close grip}');

-- ------------------------------ Pierna -------------------------------
SELECT pg_temp.seed_exercise('Sentadilla con barra', 'barra', 'sentadilla', 'externa', false,
    'cuadriceps', '{gluteo,aductores}',
    '{sentadilla,sentadilla libre,sentadilla trasera,squat}');
SELECT pg_temp.seed_exercise('Sentadilla frontal', 'barra', 'sentadilla', 'externa', false,
    'cuadriceps', '{gluteo}',
    '{front squat}');
SELECT pg_temp.seed_exercise('Sentadilla en multipower', 'multipower', 'sentadilla', 'externa', false,
    'cuadriceps', '{gluteo}',
    '{sentadilla multipower,sentadilla smith}');
SELECT pg_temp.seed_exercise('Sentadilla hack', 'maquina', 'sentadilla', 'externa', false,
    'cuadriceps', '{gluteo}',
    '{hack,hack squat}');
SELECT pg_temp.seed_exercise('Prensa de piernas', 'maquina', 'sentadilla', 'externa', false,
    'cuadriceps', '{gluteo}',
    '{prensa,prensa piernas,prensa 45,leg press}');
SELECT pg_temp.seed_exercise('Sentadilla búlgara con mancuernas', 'mancuernas', 'zancada', 'externa', true,
    'cuadriceps', '{gluteo}',
    '{bulgara,bulgaras,sentadilla bulgara}');
SELECT pg_temp.seed_exercise('Zancadas con mancuernas', 'mancuernas', 'zancada', 'externa', true,
    'cuadriceps', '{gluteo}',
    '{zancadas,lunges,estocadas}');
SELECT pg_temp.seed_exercise('Extensión de cuádriceps', 'maquina', 'aislamiento', 'externa', false,
    'cuadriceps', '{}',
    '{extension cuadriceps,extensiones cuadriceps,leg extension,cuadriceps maquina}');
SELECT pg_temp.seed_exercise('Peso muerto', 'barra', 'bisagra_cadera', 'externa', false,
    'gluteo', '{isquiotibiales,lumbar,espalda_alta}',
    '{muerto,peso muerto convencional,deadlift}');
SELECT pg_temp.seed_exercise('Peso muerto rumano', 'barra', 'bisagra_cadera', 'externa', false,
    'isquiotibiales', '{gluteo,lumbar}',
    '{rumano,rdl,peso muerto rumano barra}');
SELECT pg_temp.seed_exercise('Peso muerto rumano con mancuernas', 'mancuernas', 'bisagra_cadera', 'externa', false,
    'isquiotibiales', '{gluteo,lumbar}',
    '{rumano mancuernas}');
SELECT pg_temp.seed_exercise('Hip thrust con barra', 'barra', 'bisagra_cadera', 'externa', false,
    'gluteo', '{isquiotibiales}',
    '{hip thrust,empuje de cadera,puente gluteo barra}');
SELECT pg_temp.seed_exercise('Curl femoral tumbado', 'maquina', 'aislamiento', 'externa', false,
    'isquiotibiales', '{}',
    '{curl femoral,femoral tumbado,femoral,leg curl}');
SELECT pg_temp.seed_exercise('Curl femoral sentado', 'maquina', 'aislamiento', 'externa', false,
    'isquiotibiales', '{}',
    '{femoral sentado}');
SELECT pg_temp.seed_exercise('Abductores en máquina', 'maquina', 'aislamiento', 'externa', false,
    'gluteo', '{}',
    '{abductores,abductora,maquina abductores}');
SELECT pg_temp.seed_exercise('Aductores en máquina', 'maquina', 'aislamiento', 'externa', false,
    'aductores', '{}',
    '{aductores,aductora,maquina aductores}');
SELECT pg_temp.seed_exercise('Elevación de gemelos de pie', 'maquina', 'aislamiento', 'externa', false,
    'gemelos', '{}',
    '{gemelos,gemelo de pie,gemelos de pie,elevacion talones,calf raise}');
SELECT pg_temp.seed_exercise('Elevación de gemelos sentado', 'maquina', 'aislamiento', 'externa', false,
    'gemelos', '{}',
    '{gemelo sentado,gemelos sentado,soleo}');

-- ------------------------------ Core ---------------------------------
SELECT pg_temp.seed_exercise('Crunch en polea', 'polea', 'core', 'externa', false,
    'abdomen', '{}',
    '{crunch polea,abdominales polea}');
SELECT pg_temp.seed_exercise('Elevaciones de piernas colgado', 'peso_corporal', 'core', 'corporal_lastre', false,
    'abdomen', '{}',
    '{elevaciones piernas,elevacion de piernas,leg raises}');
SELECT pg_temp.seed_exercise('Rueda abdominal', 'otro', 'core', 'externa', false,
    'abdomen', '{}',
    '{rueda,ab wheel}');
