-- =====================================================================
-- V1 · Esquema inicial de gymApp
--
-- Ideas clave:
--  * El ejercicio es una entidad del catálogo, no texto libre. Los nombres
--    que escribe el usuario ("press plano libre", "banca"...) son alias que
--    apuntan a un ejercicio canónico.
--  * Movimiento + material = ejercicio distinto (press banca con barra no es
--    el mismo ejercicio que en multipower: sus pesos no son comparables).
--  * Una fila por serie. Nada de "40-10/50-8/45-8" en un campo de texto;
--    el texto original se guarda en raw_input sólo para trazabilidad.
--  * Sesiones, ejercicios de sesión y series usan UUID generados en el
--    cliente: la PWA puede registrar sin conexión y sincronizar después
--    con PUT idempotentes, sin duplicar nada.
-- =====================================================================

CREATE EXTENSION IF NOT EXISTS unaccent;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- Normalización de nombres: minúsculas, sin tildes, sin signos, espacios
-- colapsados. unaccent() no es IMMUTABLE, así que se envuelve indicando el
-- diccionario explícitamente para poder usarla en columnas generadas e índices.
CREATE OR REPLACE FUNCTION gym_normalize(txt text)
RETURNS text
LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT
AS $$
    SELECT btrim(regexp_replace(
               regexp_replace(lower(public.unaccent('public.unaccent'::regdictionary, txt)),
                              '[^a-z0-9]+', ' ', 'g'),
               '\s+', ' ', 'g'))
$$;

-- ---------------------------------------------------------------------
-- Usuarios. Aunque la app es personal, separar por usuario permite tener
-- un usuario "demo" con datos ficticios junto a los datos reales.
-- ---------------------------------------------------------------------
CREATE TABLE app_user (
    id            uuid PRIMARY KEY,
    email         text NOT NULL UNIQUE,
    display_name  text NOT NULL,
    is_demo       boolean NOT NULL DEFAULT false,
    timezone      text NOT NULL DEFAULT 'Europe/Madrid',   -- para agrupar por día/semana local
    created_at    timestamptz NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------
-- Catálogo
-- ---------------------------------------------------------------------
CREATE TABLE muscle (
    code        text PRIMARY KEY,               -- 'pecho', 'dorsal', ...
    name        text NOT NULL,
    body_region text NOT NULL CHECK (body_region IN ('tren_superior', 'tren_inferior', 'core'))
);

CREATE TABLE exercise (
    id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name              text NOT NULL,            -- nombre canónico: "Press banca con barra"
    equipment         text NOT NULL CHECK (equipment IN
                        ('barra', 'mancuernas', 'multipower', 'maquina', 'polea',
                         'peso_corporal', 'kettlebell', 'barra_z', 'banda', 'otro')),
    movement_pattern  text NOT NULL CHECK (movement_pattern IN
                        ('empuje_horizontal', 'empuje_vertical', 'traccion_horizontal',
                         'traccion_vertical', 'sentadilla', 'bisagra_cadera', 'zancada',
                         'aislamiento', 'core', 'acarreo')),
    -- Cómo interpretar weight_kg de sus series:
    --   externa          -> peso de la barra/mancuerna/máquina
    --   corporal_lastre  -> lastre añadido al peso corporal (dominadas, fondos)
    --   corporal_asistida-> asistencia que se resta (dominadas asistidas)
    load_type         text NOT NULL DEFAULT 'externa' CHECK (load_type IN
                        ('externa', 'corporal_lastre', 'corporal_asistida')),
    is_unilateral     boolean NOT NULL DEFAULT false,
    -- NULL = catálogo global; con valor = ejercicio creado por ese usuario
    owner_id          uuid REFERENCES app_user (id) ON DELETE CASCADE,
    created_at        timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_exercise_owner_name
    ON exercise (COALESCE(owner_id, '00000000-0000-0000-0000-000000000000'::uuid), gym_normalize(name));

-- Músculos trabajados. factor = cuánto cuenta una serie para ese músculo en
-- el volumen semanal (convención habitual: primario 1.0, secundario 0.5).
CREATE TABLE exercise_muscle (
    exercise_id  bigint NOT NULL REFERENCES exercise (id) ON DELETE CASCADE,
    muscle_code  text   NOT NULL REFERENCES muscle (code),
    role         text   NOT NULL CHECK (role IN ('primario', 'secundario')),
    factor       numeric(3, 2) NOT NULL DEFAULT 1.0 CHECK (factor > 0 AND factor <= 1),
    PRIMARY KEY (exercise_id, muscle_code)
);
-- Exactamente un músculo primario por ejercicio (como máximo, a nivel de índice)
CREATE UNIQUE INDEX ux_exercise_one_primary ON exercise_muscle (exercise_id) WHERE role = 'primario';

-- Alias: cualquier forma de escribir un ejercicio apunta a su id.
CREATE TABLE exercise_alias (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    exercise_id  bigint NOT NULL REFERENCES exercise (id) ON DELETE CASCADE,
    alias        text   NOT NULL,
    alias_norm   text   GENERATED ALWAYS AS (gym_normalize(alias)) STORED,
    -- NULL = alias del catálogo; con valor = alias aprendido de ese usuario
    owner_id     uuid REFERENCES app_user (id) ON DELETE CASCADE,
    source       text NOT NULL DEFAULT 'catalogo' CHECK (source IN ('catalogo', 'usuario', 'aprendido')),
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_alias_owner_norm
    ON exercise_alias (COALESCE(owner_id, '00000000-0000-0000-0000-000000000000'::uuid), alias_norm);
-- Búsqueda difusa por trigramas ("pres plano" -> "press plano libre")
CREATE INDEX ix_alias_trgm ON exercise_alias USING gin (alias_norm gin_trgm_ops);

-- ---------------------------------------------------------------------
-- Entrenamientos
-- ---------------------------------------------------------------------
CREATE TABLE workout_session (
    id            uuid PRIMARY KEY,               -- generado en el cliente
    user_id       uuid NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    label         text,                           -- "Empuje A", "Pierna"... sirve para "repetir sesión"
    started_at    timestamptz NOT NULL,
    ended_at      timestamptz,
    session_rpe   smallint CHECK (session_rpe BETWEEN 1 AND 10),  -- cansancio global de la sesión
    notes         text,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    CHECK (ended_at IS NULL OR ended_at >= started_at)
);
CREATE INDEX ix_session_user_started ON workout_session (user_id, started_at DESC);

CREATE TABLE session_exercise (
    id           uuid PRIMARY KEY,
    session_id   uuid   NOT NULL REFERENCES workout_session (id) ON DELETE CASCADE,
    exercise_id  bigint NOT NULL REFERENCES exercise (id),
    position     smallint NOT NULL CHECK (position >= 0),
    notes        text,
    UNIQUE (session_id, position) DEFERRABLE INITIALLY DEFERRED
);
CREATE INDEX ix_session_exercise_exercise ON session_exercise (exercise_id);

CREATE TABLE exercise_set (
    id                   uuid PRIMARY KEY,
    session_exercise_id  uuid NOT NULL REFERENCES session_exercise (id) ON DELETE CASCADE,
    position             smallint NOT NULL CHECK (position >= 0),
    set_type             text NOT NULL DEFAULT 'efectiva' CHECK (set_type IN
                           ('calentamiento', 'efectiva', 'backoff', 'dropset')),
    weight_kg            numeric(6, 2) NOT NULL DEFAULT 0 CHECK (weight_kg >= 0),
    reps                 smallint NOT NULL CHECK (reps > 0 AND reps <= 100),
    rir                  numeric(3, 1) CHECK (rir >= 0 AND rir <= 10),   -- repeticiones en reserva
    raw_input            text,                    -- texto original si vino del parser
    performed_at         timestamptz,
    UNIQUE (session_exercise_id, position) DEFERRABLE INITIALLY DEFERRED
);

-- ---------------------------------------------------------------------
-- Medidas corporales (tabla ancha: pocas medidas, fijas y conocidas;
-- más simple de consultar y validar que un modelo clave-valor).
-- ---------------------------------------------------------------------
CREATE TABLE body_measurement (
    id            uuid PRIMARY KEY,
    user_id       uuid NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    measured_on   date NOT NULL,
    weight_kg     numeric(5, 2) CHECK (weight_kg > 0),
    height_cm     numeric(5, 1) CHECK (height_cm > 0),
    body_fat_pct  numeric(4, 1) CHECK (body_fat_pct BETWEEN 2 AND 70),
    chest_cm      numeric(5, 1) CHECK (chest_cm > 0),
    waist_cm      numeric(5, 1) CHECK (waist_cm > 0),
    hip_cm        numeric(5, 1) CHECK (hip_cm > 0),
    arm_cm        numeric(5, 1) CHECK (arm_cm > 0),
    thigh_cm      numeric(5, 1) CHECK (thigh_cm > 0),
    notes         text,
    UNIQUE (user_id, measured_on)
);

-- ---------------------------------------------------------------------
-- Check-in diario de 3 toques (1 = muy mal, 5 = muy bien; en estrés
-- 1 = nada estresado, 5 = muy estresado).
-- ---------------------------------------------------------------------
CREATE TABLE daily_checkin (
    user_id      uuid NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    day          date NOT NULL,
    sleep        smallint NOT NULL CHECK (sleep  BETWEEN 1 AND 5),
    stress       smallint NOT NULL CHECK (stress BETWEEN 1 AND 5),
    energy       smallint NOT NULL CHECK (energy BETWEEN 1 AND 5),
    sleep_hours  numeric(3, 1) CHECK (sleep_hours BETWEEN 0 AND 24),
    notes        text,
    PRIMARY KEY (user_id, day)
);
