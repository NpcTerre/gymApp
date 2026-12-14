# Login y despliegue

Objetivo: usar la PWA a diario desde el móvil (instalada, con HTTPS y
offline), con los datos reales en una base de datos privada, y tener además
una demo pública con datos ficticios para el portfolio. Coste: 0 €.

## Arquitectura

```
                 HTTPS (Render)                         TLS + contraseña
móvil (PWA) ───► gymapp.onrender.com ── Spring Boot ──► Neon: proyecto "gymapp"       (datos reales)
                   PWA estática + /api

visitas     ───► gymapp-demo.onrender.com ─ perfil demo ─► Neon: proyecto "gymapp-demo" (datos ficticios)
```

| Pieza | Servicio | Plan gratuito |
|---|---|---|
| App (PWA + API, una sola imagen Docker) | [Render](https://render.com/docs/free) | 512 MB, 0,1 CPU, HTTPS automático. Se duerme tras 15 min sin visitas y tarda ~1 min en despertar. 750 h/mes por cuenta, compartidas entre servicios (dormidos no gastan) |
| PostgreSQL | [Neon](https://neon.com/docs/introduction/plans) | Hasta 100 proyectos, 0,5-1 GB cada uno. Se suspende tras 5 min sin uso y despierta en ~1 s |

Por qué así:

- **Una sola imagen** ([`Dockerfile`](../Dockerfile)): Spring Boot sirve también
  la PWA compilada. Mismo dominio, así que no hace falta CORS y la cookie de
  sesión puede ser `SameSite=Strict`.
- **Que se duerma no importa tanto en una PWA offline.** La app abre al
  instante desde la caché del service worker y lo que apuntes va a la cola
  de envíos; se manda cuando el servidor despierta.
- **Neon y no Postgres de Render**: el Postgres gratuito de Render caduca a
  los 30 días.
- **Dos proyectos de Neon separados**: la demo no comparte ni servidor ni
  credenciales con tus datos.
- Descartados: Fly.io y Railway (ya no tienen plan gratuito permanente),
  Koyeb (sólo un servicio gratis), Oracle Cloud Always Free (no se duerme,
  pero toca administrar una VM, el TLS y las actualizaciones).

## Seguridad

| Qué | Cómo |
|---|---|
| Credenciales | Usuario y **hash BCrypt** de la contraseña en variables de entorno de Render. Nunca en el repositorio ni en claro |
| Sesión | JWT firmado (HS256) en una cookie `HttpOnly; Secure; SameSite=Strict; Path=/api`. El JavaScript de la página no puede leerla (XSS) y otras webs no pueden usarla (CSRF) |
| Duración | 60 días, renovada al abrir la app: mientras la uses, no caduca. Si caduca, lo apuntado sigue en el móvil y se envía al volver a entrar |
| Fuerza bruta | Máx. 5 fallos por IP y 30 en total cada 15 min (HTTP 429), más el coste de BCrypt |
| API | Todo `/api/**` exige sesión salvo `login`, `logout` e `info`. Cada cuenta sólo accede a sus datos; `/api/users` sólo para el propietario. Tests en [`AuthIntegrationTest`](../backend/src/test/java/com/npcterre/gymapp/auth/AuthIntegrationTest.java): sin cookie, token caducado, manipulado, sin firmar o de otro emisor → 401 |
| Cabeceras | CSP `default-src 'self'`, `frame-ancestors 'none'`, `nosniff`, HSTS |
| Base de datos | Sólo la conoce el backend. Conexión con TLS obligatorio (`sslmode=require`) y contraseña larga generada por Neon. El importador de notas pasa por la API, no por la base de datos |
| Arranque seguro | Si falta el usuario, el hash o la clave de firma (o son débiles), la app **no arranca** en vez de quedar abierta |
| Cerrar sesión | Borra la cookie y todos los datos guardados en el móvil (incluida la caché offline) |

Límite conocido: en el plan gratuito de Neon no se puede restringir por IP,
así que la base de datos es accesible desde Internet para quien tenga la
contraseña (como cualquier Postgres gestionado sin red privada). La
contraseña sólo está en Render.

## Pasos (una sola vez, ~20 minutos)

### 1. Bases de datos en Neon

1. Entra en <https://neon.com> → *Sign up* con tu cuenta de GitHub.
2. *New project*:
   - Nombre: `gymapp`
   - Postgres 17, región **AWS Europe Central 1 (Frankfurt)**
3. En el panel del proyecto, *Connect*. Desactiva **Connection pooling**
   (Flyway y Hibernate van mejor con conexión directa) y copia los datos.
   Neon te da algo como:
   ```
   postgresql://neondb_owner:AbC123xyz@ep-cool-name-123456.eu-central-1.aws.neon.tech/neondb?sslmode=require
   ```
   De ahí salen las tres variables:
   ```
   DB_URL=jdbc:postgresql://ep-cool-name-123456.eu-central-1.aws.neon.tech/neondb?sslmode=require
   DB_USER=neondb_owner
   DB_PASSWORD=AbC123xyz
   ```
   (Delante `jdbc:`, y el usuario y la contraseña van aparte, no en la URL.)
4. Repite con un segundo proyecto llamado `gymapp-demo` y guarda sus tres
   valores aparte.

No hace falta crear tablas: Flyway las crea al arrancar.

### 2. Tu contraseña de la app

Elige una contraseña (larga) y saca su hash BCrypt. Con Docker:

```bash
docker run --rm -it httpd:2.4-alpine htpasswd -nBC 12 ""
```

Escribe la contraseña dos veces. Sale algo como
`:$2y$12$Qp1u...` → copia todo **menos los dos puntos del principio**. Ése
es `APP_AUTH_PASSWORD_HASH`. La contraseña en sí no se guarda en ningún sitio.

### 3. Render

1. Entra en <https://render.com> → *Get started* con tu cuenta de GitHub y
   dale acceso al repositorio `gymApp`.
2. *New* → **Blueprint** → elige `NpcTerre/gymApp`, rama `main`. Render lee
   [`render.yaml`](../render.yaml) y propone dos servicios: `gymapp` y `gymapp-demo`.
3. Rellena los valores que pide:

   | Servicio | Variable | Valor |
   |---|---|---|
   | gymapp | `DB_URL`, `DB_USER`, `DB_PASSWORD` | los del proyecto `gymapp` de Neon |
   | gymapp | `APP_AUTH_USERNAME` | el usuario con el que quieres entrar, p. ej. `daniel` |
   | gymapp | `APP_AUTH_PASSWORD_HASH` | el hash del paso 2 |
   | gymapp-demo | `DB_URL`, `DB_USER`, `DB_PASSWORD` | los del proyecto `gymapp-demo` |

   `APP_AUTH_JWT_SECRET` la genera Render sola.
4. *Apply*. El primer despliegue tarda unos minutos (compila la PWA y el
   backend). Las URLs salen arriba en cada servicio, del estilo
   `https://gymapp-xxxx.onrender.com`.

A partir de ahí, cada vez que se fusiona algo en `main` y el CI pasa, Render
despliega solo (`autoDeployTrigger: checksPass`).

### 4. Instalar la PWA en el móvil

1. Abre la URL de `gymapp` en el móvil (la primera vez puede tardar ~1 min
   si el servidor estaba dormido) y entra con tu usuario y contraseña.
2. Instálala:
   - **Android (Chrome)**: menú ⋮ → *Instalar aplicación*.
   - **iPhone (Safari)**: botón Compartir → *Añadir a pantalla de inicio*.
3. Ábrela una vez con conexión desde el icono: ya queda guardada para usarla
   sin cobertura.

### 5. Dar cuenta a otra persona (opcional)

Para que un compañero use la app con sus propios datos:

1. En tu móvil, pestaña **Historial** → *Cuentas de otras personas*.
2. Elige su usuario (3-30 caracteres: letras sin tilde, números, `.`, `-`, `_`),
   su nombre y una contraseña de al menos 8 caracteres → *Crear cuenta*.
3. Pásale la URL, el usuario y la contraseña. Al entrar puede cambiarla en
   *Historial → Cambiar contraseña*. Si la olvida, desde tu lista de cuentas
   le pones una nueva (*Nueva contraseña*).

Cómo funciona: el token de sesión lleva el id de la cuenta y todas las
consultas filtran por él, así que cada cuenta sólo ve y modifica sus entrenos,
medidas, gimnasios, objetivos y alias. Sus contraseñas se guardan sólo como
hash BCrypt en `app_user`. No hay registro abierto: sólo el propietario
(el usuario de `APP_AUTH_USERNAME`) crea cuentas, y su propia contraseña sigue
cambiándose en Render. Tests en
[`MultiUserIntegrationTest`](../backend/src/test/java/com/npcterre/gymapp/auth/MultiUserIntegrationTest.java).

Límite conocido: cambiar una contraseña no cierra las sesiones ya abiertas con
la anterior (el token es *stateless*; caduca a los 60 días sin uso).

## Cargar tus notas antiguas en la base de datos desplegada

El importador ([`tools/import`](../tools/import)) habla con la API por HTTPS
con tu usuario, igual que la app. En tu ordenador:

```bash
cd tools/import

# Si ya tienes el análisis hecho (nombres.csv revisado), cópialo a
# datos-privados/importacion/ (está en .gitignore). Si no:
python -m gymimport analizar ~/Descargas/notas-gym/        # y revisa nombres.csv

python -m gymimport cargar --simular                        # comprueba qué se enviaría
python -m gymimport cargar --api https://gymapp-xxxx.onrender.com --usuario daniel
# Contraseña: (se pide por teclado y no se guarda)
```

- Si el servidor estaba dormido, el login espera hasta que despierte.
- Es idempotente: si corriges algo en `nombres.csv` y vuelves a cargar, se
  sustituyen esas sesiones, no se duplican.
- Antes de la carga buena puedes probar contra la demo o en local
  (`--api http://localhost:8080 --usuario dev`, contraseña `dev`).

## Mantenimiento

- **Cambiar la contraseña**: genera otro hash (paso 2), cámbialo en Render →
  `gymapp` → *Environment*. Se redespliega solo.
- **Cerrar todas las sesiones** (p. ej. si pierdes el móvil): en *Environment*,
  cambia `APP_AUTH_JWT_SECRET` por otro valor (`openssl rand -base64 48`).
  Todos los tokens anteriores dejan de valer.
- **Copia de seguridad**: Neon guarda historial para restaurar de las últimas
  horas. Para una copia propia:
  `pg_dump "postgresql://usuario:contraseña@host/neondb?sslmode=require" > datos-privados/gymapp.dump`
  (`datos-privados/` y `*.dump` están en `.gitignore`).
- **La demo** regenera sus datos ficticios cada vez que arranca, así que
  lo que escriban las visitas desaparece en cuanto se duerme.
