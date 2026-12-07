-- =====================================================================
-- V5 · Medidas corporales
--
-- La tabla body_measurement ya existía desde V1 (tabla ancha, una fila por
-- día). Aquí se completa:
--  * Más perímetros habituales (cuello, hombros, antebrazo, gemelo).
--  * Una fila de ajustes por usuario: qué medidas quiere apuntar y cada
--    cuántos días toca pesarse y medirse (para el recordatorio).
--  * Vista de peso medio semanal: el peso diario oscila ±1 kg por agua y
--    comida; la media de la semana es lo que de verdad indica la tendencia.
-- =====================================================================

ALTER TABLE body_measurement
    ADD COLUMN neck_cm      numeric(5, 1) CHECK (neck_cm > 0),
    ADD COLUMN shoulders_cm numeric(5, 1) CHECK (shoulders_cm > 0),
    ADD COLUMN forearm_cm   numeric(5, 1) CHECK (forearm_cm > 0),
    ADD COLUMN calf_cm      numeric(5, 1) CHECK (calf_cm > 0),
    ADD COLUMN updated_at   timestamptz NOT NULL DEFAULT now();

-- Los ids de las filas existentes ya eran UUID; para las nuevas los genera la
-- base de datos (la clave natural para la API es el día: PUT /measurements/{día}).
ALTER TABLE body_measurement ALTER COLUMN id SET DEFAULT gen_random_uuid();

CREATE TABLE body_settings (
    user_id             uuid PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    -- claves de la API ("weightKg", "waistCm"...) en el orden en que se muestran
    fields              text[] NOT NULL DEFAULT '{weightKg,waistCm,chestCm,armCm,thighCm,hipCm}',
    weigh_every_days    smallint NOT NULL DEFAULT 7  CHECK (weigh_every_days   BETWEEN 1 AND 90),
    measure_every_days  smallint NOT NULL DEFAULT 14 CHECK (measure_every_days BETWEEN 1 AND 180),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    CHECK (cardinality(fields) BETWEEN 1 AND 12),
    CHECK (fields <@ ARRAY['weightKg', 'heightCm', 'bodyFatPct', 'chestCm', 'waistCm', 'hipCm', 'armCm',
                           'thighCm', 'neckCm', 'shouldersCm', 'forearmCm', 'calfCm']::text[])
);

-- Peso medio por semana (lunes a domingo).
CREATE VIEW v_weekly_body_weight AS
SELECT
    user_id,
    date_trunc('week', measured_on)::date      AS week_start,
    round(avg(weight_kg), 2)                    AS avg_weight_kg,
    min(weight_kg)                              AS min_weight_kg,
    max(weight_kg)                              AS max_weight_kg,
    count(*)                                    AS weigh_ins
FROM body_measurement
WHERE weight_kg IS NOT NULL
GROUP BY user_id, date_trunc('week', measured_on);
