-- ---------------------------------------------------------------------
-- Varias cuentas. El propietario sigue entrando con APP_AUTH_USERNAME y
-- APP_AUTH_PASSWORD_HASH (variables de entorno); las cuentas que crea él
-- (p. ej. un compañero de gimnasio) guardan aquí su usuario y el hash
-- BCrypt de su contraseña. Los datos ya estaban separados por user_id,
-- así que no se toca ninguna fila existente.
-- ---------------------------------------------------------------------
ALTER TABLE app_user
    ADD COLUMN username      text,
    ADD COLUMN password_hash text,
    ALTER COLUMN email DROP NOT NULL;

ALTER TABLE app_user
    ADD CONSTRAINT ck_app_user_username CHECK (username ~ '^[a-z0-9._-]{3,30}$'),
    ADD CONSTRAINT ck_app_user_login CHECK ((username IS NULL) = (password_hash IS NULL));

CREATE UNIQUE INDEX ux_app_user_username ON app_user (username);
