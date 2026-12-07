-- =====================================================================
-- Datos de demostración (FICTICIOS). Sólo se cargan con el perfil "demo".
--
-- Migración repetible: borra el usuario demo y lo regenera. Simula
-- 12 semanas de una rutina empuje/tirón/pierna con progresión, algo de
-- ruido, semanas malas (exámenes), pesajes 3 veces por semana y medidas
-- con cinta métrica cada dos semanas.
-- setseed() hace que los datos sean siempre los mismos.
-- =====================================================================

DELETE FROM app_user WHERE id = 'd3300000-0000-4000-8000-000000000001';

INSERT INTO app_user (id, email, display_name, is_demo)
VALUES ('d3300000-0000-4000-8000-000000000001', 'demo@gymapp.local', 'Usuario demo', true);

-- Medidas que apunta el usuario demo: peso cada semana, cinta cada 2 semanas
INSERT INTO body_settings (user_id, fields, weigh_every_days, measure_every_days)
VALUES ('d3300000-0000-4000-8000-000000000001', '{weightKg,waistCm,chestCm,armCm,thighCm,hipCm}', 7, 14);

DO $$
DECLARE
    v_user     constant uuid := 'd3300000-0000-4000-8000-000000000001';
    v_start    constant date := (date_trunc('week', current_date) - interval '12 weeks')::date;
    -- rutina: etiqueta, día de la semana (0 = lunes), ejercicios (alias), peso inicial, incremento semanal
    v_plan     constant jsonb := '[
      {"label":"Empuje","dow":0,"ex":[["press banca",60,1.25],["press inclinado mancuernas",22,0.5],["press militar",37.5,0.6],["laterales",8,0.2],["triceps polea",25,0.6]]},
      {"label":"Tirón","dow":1,"ex":[["dominadas",0,0.6],["remo barra",55,1.0],["jalon estrecho",50,1.0],["face pull",20,0.4],["curl barra z",25,0.5]]},
      {"label":"Pierna","dow":3,"ex":[["sentadilla",80,2.0],["rumano",70,1.5],["prensa",140,4.0],["curl femoral",35,0.8],["gemelos",60,1.5]]},
      {"label":"Torso","dow":4,"ex":[["press plano mancuernas",26,0.5],["remo polea",55,1.0],["press hombro mancuernas",18,0.4],["curl martillo",12,0.25],["fondos",0,0.5]]}
    ]';
    v_week     int;
    v_day      jsonb;
    v_ex       jsonb;
    v_session  uuid;
    v_se       uuid;
    v_date     date;
    v_pos      int;
    v_set      int;
    v_weight   numeric;
    v_reps     int;
    v_bad      boolean;
    v_ex_id    bigint;
BEGIN
    PERFORM setseed(0.42);

    FOR v_week IN 0..11 LOOP
        -- semanas 5 y 9: exámenes -> se rinde algo peor y se salta un día
        v_bad := v_week IN (5, 9);

        -- pesaje lunes, miércoles y viernes (volumen limpio: ~+0,17 kg/semana
        -- con ±0,4 kg de ruido diario) y cinta métrica cada dos semanas
        FOR i IN 0..2 LOOP
            INSERT INTO body_measurement (user_id, measured_on, weight_kg, height_cm, chest_cm, waist_cm,
                                          hip_cm, arm_cm, thigh_cm)
            SELECT v_user, v_start + v_week * 7 + i * 2,
                   round((74 + (v_week * 7 + i * 2) * 0.025 + random() * 0.8 - 0.4)::numeric, 1),
                   CASE WHEN full_day THEN 178 END,
                   CASE WHEN full_day THEN round((98 + v_week * 0.17 + random() * 0.4)::numeric, 1) END,
                   CASE WHEN full_day THEN round((81 + v_week * 0.04 + random() * 0.4)::numeric, 1) END,
                   CASE WHEN full_day THEN round((95 + v_week * 0.05 + random() * 0.3)::numeric, 1) END,
                   CASE WHEN full_day THEN round((35 + v_week * 0.07 + random() * 0.2)::numeric, 1) END,
                   CASE WHEN full_day THEN round((56 + v_week * 0.12 + random() * 0.3)::numeric, 1) END
            FROM (SELECT i = 0 AND v_week % 2 = 0 AS full_day) d;
        END LOOP;

        -- check-in diario
        FOR i IN 0..6 LOOP
            INSERT INTO daily_checkin (user_id, day, sleep, stress, energy, sleep_hours)
            VALUES (v_user, v_start + v_week * 7 + i,
                    CASE WHEN v_bad THEN 2 + floor(random() * 2) ELSE 3 + floor(random() * 3) END,
                    CASE WHEN v_bad THEN 4 + floor(random() * 2) ELSE 1 + floor(random() * 3) END,
                    CASE WHEN v_bad THEN 2 + floor(random() * 2) ELSE 3 + floor(random() * 3) END,
                    CASE WHEN v_bad THEN 5.5 + round(random()::numeric, 1) ELSE 7 + round(random()::numeric, 1) END);
        END LOOP;

        FOR v_day IN SELECT * FROM jsonb_array_elements(v_plan) LOOP
            CONTINUE WHEN v_bad AND v_day ->> 'label' = 'Torso';

            v_date    := v_start + v_week * 7 + (v_day ->> 'dow')::int;
            v_session := gen_random_uuid();
            INSERT INTO workout_session (id, user_id, label, started_at, ended_at, session_rpe)
            VALUES (v_session, v_user, v_day ->> 'label',
                    (v_date + time '18:30') AT TIME ZONE 'Europe/Madrid',
                    (v_date + time '19:45') AT TIME ZONE 'Europe/Madrid',
                    CASE WHEN v_bad THEN 8 ELSE 6 + floor(random() * 2) END);

            v_pos := 0;
            FOR v_ex IN SELECT * FROM jsonb_array_elements(v_day -> 'ex') LOOP
                SELECT exercise_id INTO STRICT v_ex_id
                FROM exercise_alias WHERE owner_id IS NULL AND alias_norm = gym_normalize(v_ex ->> 0);

                v_se := gen_random_uuid();
                INSERT INTO session_exercise (id, session_id, exercise_id, position)
                VALUES (v_se, v_session, v_ex_id, v_pos);
                v_pos := v_pos + 1;

                -- peso de trabajo: inicial + progresión, redondeado a 1,25 kg
                v_weight := (v_ex ->> 1)::numeric + (v_ex ->> 2)::numeric * v_week
                            * CASE WHEN v_bad THEN 0.9 ELSE 1 END;
                v_weight := round(v_weight / 1.25) * 1.25;

                -- serie de calentamiento en los básicos con barra
                IF (v_ex ->> 1)::numeric >= 50 THEN
                    INSERT INTO exercise_set (id, session_exercise_id, position, set_type, weight_kg, reps, rir)
                    VALUES (gen_random_uuid(), v_se, 0, 'calentamiento', round(v_weight * 0.5 / 2.5) * 2.5, 10, NULL);
                END IF;

                FOR v_set IN 1..3 LOOP
                    -- aislamiento (pesos bajos) en rangos más altos, como se suele entrenar
                    v_reps := greatest(4, 10 - v_set - floor(random() * 2)::int - CASE WHEN v_bad THEN 1 ELSE 0 END
                                          + CASE WHEN (v_ex ->> 1)::numeric < 40 THEN 3 ELSE 0 END);
                    INSERT INTO exercise_set (id, session_exercise_id, position, set_type, weight_kg, reps, rir)
                    VALUES (gen_random_uuid(), v_se, v_set, 'efectiva', v_weight, v_reps,
                            greatest(0, 3 - floor(random() * 2)::int + CASE WHEN v_bad THEN -2 ELSE 0 END));
                END LOOP;
            END LOOP;
        END LOOP;
    END LOOP;
END $$;
