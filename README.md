# gymApp

App personal para registrar entrenamientos desde el móvil en pocos segundos y
analizar la progresión: 1RM estimado, volumen semanal por músculo, medidas
corporales y, más adelante, cómo influyen el sueño, el estrés y los exámenes en
el rendimiento.

> Estado: MVP. API + PWA para apuntar series en segundos, también sin cobertura.
> Login y despliegue en Render + Neon (0 €), con una demo pública de datos
> ficticios (usuario `demo`, contraseña `demo`).

## El problema

Antes apuntaba los entrenos en el bloc de notas del móvil:

```
Press Plano Libre 40-10/50-8/45-8
```

El mismo ejercicio acababa escrito de cinco formas distintas y era imposible
sacar métricas. Esta app separa **qué ejercicio** (catálogo con alias), **cómo
lo hice** (una fila por serie) y **cómo lo escribo** (un parser que entiende esa
notación rápida).

<p>
  <img src="docs/img/registro.png" width="240" alt="Registro de series: plan de la última vez y un toque por serie">
  <img src="docs/img/texto-rapido.png" width="240" alt="Entrada rápida con la notación del bloc de notas">
  <img src="docs/img/progreso.png" width="240" alt="Progresión del 1RM estimado de un ejercicio">
</p>

## Stack

| Parte | Tecnología |
|---|---|
| API | Java 21, Spring Boot 4, Spring Data JPA, JdbcClient |
| Base de datos | PostgreSQL 17, migraciones con Flyway, `pg_trgm` + `unaccent` |
| Seguridad | Spring Security, JWT (Nimbus) en cookie HttpOnly, BCrypt |
| Tests | JUnit 5, Testcontainers (PostgreSQL real), MockMvc |
| Despliegue | Docker, Render, Neon, GitHub Actions |
| PWA | Preact + Vite, service worker propio, cola offline, gráficas SVG, Vitest |
| Importador | Python 3 sin dependencias ([`tools/import`](tools/import)) |

## Arrancar en local

Requisitos: JDK 21 y Docker.

```bash
docker compose up -d                      # PostgreSQL en localhost:5432
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev    # entrar con dev / dev
./mvnw spring-boot:run -Dspring-boot.run.profiles=demo   # 12 semanas de datos ficticios, demo / demo
./mvnw verify                             # tests (levanta su propio PostgreSQL)
```

Y la PWA, en otra terminal (requiere Node 20+):

```bash
cd frontend
npm install
npm run dev                               # http://localhost:5173 (reenvía /api al backend)
npm test
```

Detalles y decisiones de la PWA (registro en un toque, offline, cola de envíos)
en [docs/pwa.md](docs/pwa.md).

Variables de entorno: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `APP_AUTH_USERNAME`,
`APP_AUTH_PASSWORD_HASH` (BCrypt), `APP_AUTH_JWT_SECRET`, `APP_OWNER_NAME` y
`APP_CORS_ORIGINS` (sólo si la PWA se sirve desde otro dominio). Sin las de
`APP_AUTH_*` la app no arranca, salvo con los perfiles `dev` o `demo`.

## Login y despliegue

Login con JWT en cookie `HttpOnly; Secure; SameSite=Strict`. El propietario
entra con las credenciales de las variables de entorno y puede crear cuentas
para otras personas desde la app (cada una ve sólo sus datos). Desplegado en Render (Docker, HTTPS) con PostgreSQL en Neon, todo en planes
gratuitos. Pasos, decisiones y medidas de seguridad en
[docs/despliegue.md](docs/despliegue.md).

## API

Todo exige sesión (cookie de la PWA o `Authorization: Bearer`) salvo `login`, `logout` e `info`.

| Método | Ruta | Para qué |
|---|---|---|
| POST | `/api/auth/login` | Usuario y contraseña → cookie de sesión |
| GET | `/api/auth/me` | Quién soy (renueva la sesión si tiene más de un día) |
| POST | `/api/auth/logout` | Borra la cookie |
| GET | `/api/auth/info` | Público: si es la demo, sus credenciales |
| GET | `/api/exercises?q=press plano` | Autocompletado (exacto por alias, si no difuso). Sin `q`: recientes |
| GET | `/api/exercises/catalog` | Catálogo completo con alias (la PWA lo guarda para buscar sin conexión) |
| POST | `/api/exercises/{id}/aliases` | Confirmar que un texto es ese ejercicio: se aprende el alias |
| POST | `/api/quick-log/parse` | Texto rápido → series + ejercicio sugerido |
| PUT | `/api/sessions/{id}` | Guardar la sesión completa (idempotente, apto para cola offline) |
| GET | `/api/sessions`, `/api/sessions/{id}` | Historial |
| GET | `/api/sessions/repeat?label=Empuje` | Borrador con los ejercicios y pesos de la última sesión |
| GET | `/api/metrics/progression/{exerciseId}` | Mejor 1RM estimado, serie top y volumen por sesión |
| GET | `/api/metrics/weekly-volume?weeks=8` | Series efectivas por músculo y semana |
| PUT | `/api/body/measurements/{día}` | Medidas de un día (`2026-12-07`): idempotente, sustituye ese día |
| GET | `/api/body/measurements?days=365` | Historial de medidas corporales |
| DELETE | `/api/body/measurements/{día}` | Borrar las medidas de un día |
| GET/PUT | `/api/body/settings` | Qué medidas sigues y cada cuántos días toca pesarse y medirse |
| GET | `/api/body/relative-strength?weeks=12` | 1RM estimado ÷ peso corporal por semana en los básicos |
| GET | `/api/metrics/muscle-volume?weeks=12` | Series por músculo y semana con el objetivo de cada músculo, para el panel |
| GET | `/api/metrics/records` | Récords por ejercicio (1RM estimado, peso, volumen) |
| GET/PUT | `/api/training/settings` | Objetivo (hipertrofia, fuerza, mantenimiento) y zonas delicadas |
| GET | `/api/training/load-suggestions` | Qué peso toca la próxima vez en cada ejercicio |

Métricas, reglas de las sugerencias de carga y el resto de rutas en
[docs/metricas.md](docs/metricas.md).

### Notación rápida

```
Press Plano Libre 40-10/50-8/45-8     peso-reps; separadores / ; | o espacio
press banca 60x8 r2 / 62,5x6 rir1     "x" también vale, coma decimal, RIR
sentadilla c40-10 100-5x3             c = calentamiento; x3 = 3 series iguales
remo barra 3x10@60                    series x reps @ peso
dominadas 10/8/7                      sólo reps = peso corporal
dominadas +10-6                       lastre
curl z 30-10 rpe8                     RPE 8 = RIR 2
```

Lo que no entiende lo devuelve como aviso en vez de descartarlo.

## Importar las notas antiguas

[`tools/import`](tools/import) lee el texto del bloc de notas, detecta fechas y
ejercicios con la misma gramática que la app, sugiere el ejercicio del catálogo
para cada nombre distinto y genera una tabla para asignar los dudosos una sola
vez. Después carga las sesiones con la API.

## Modelo de datos

Diagrama y decisiones de diseño en [docs/modelo-datos.md](docs/modelo-datos.md).
Migraciones en [`backend/src/main/resources/db/migration`](backend/src/main/resources/db/migration):

1. `V1__esquema_inicial.sql`: tablas, restricciones y normalización.
2. `V2__catalogo_ejercicios.sql`: 16 músculos, 65 ejercicios y ~250 alias en español.
3. `V3__vistas_metricas.sql`: 1RM estimado, progresión y volumen semanal por músculo.
4. `V4__catalogo_ampliado.sql`: 17 ejercicios de máquina y polea y ~60 alias más, sacados de importar notas reales.
5. `V5__medidas_corporales.sql`: medidas corporales ampliadas y sus ajustes.
6. `V6__objetivos_entrenamiento.sql`: objetivo, zonas delicadas y rangos personalizados por músculo y ejercicio.

## Privacidad

Los datos reales no van en el repositorio: el usuario propietario se crea a
partir de variables de entorno y la demo pública usa sólo el perfil `demo`
con datos ficticios.

## Hoja de ruta

- [x] Modelo de datos, catálogo y API del MVP
- [x] PWA: registrar una serie en menos de 10 s, "repetir sesión", gráfica de progresión, offline
- [x] Importar las notas antiguas del bloc de notas ([`tools/import`](tools/import))
- [x] Sugerencias de carga (doble progresión, vuelta tras un parón), objetivos de volumen por músculo, récords
- [x] Medidas corporales: peso medio semanal, tendencia, indicadores y fuerza relativa ([detalles](docs/medidas.md))
- [ ] Check-in diario en la PWA
- [ ] Calendario (iCal): horas de estudio, exámenes, días cargados
- [x] Login y despliegue con demo pública
