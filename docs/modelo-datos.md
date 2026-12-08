# Modelo de datos

```mermaid
erDiagram
    app_user ||--o{ workout_session : registra
    app_user ||--o{ body_measurement : mide
    app_user ||--o{ daily_checkin : "check-in"
    workout_session ||--|{ session_exercise : contiene
    session_exercise ||--|{ exercise_set : "series"
    exercise ||--o{ session_exercise : "se hace en"
    exercise ||--|{ exercise_alias : "se escribe como"
    exercise ||--|{ exercise_muscle : trabaja
    muscle ||--o{ exercise_muscle : ""

    exercise {
        bigint id PK
        text name "Press banca con barra"
        text equipment "barra, mancuernas, multipower..."
        text movement_pattern "empuje_horizontal..."
        text load_type "externa | corporal_lastre | corporal_asistida"
        uuid owner_id "NULL = catálogo global"
    }
    exercise_alias {
        text alias "press plano libre"
        text alias_norm "generada: sin tildes ni mayúsculas"
        uuid owner_id "NULL = catálogo, si no aprendido"
    }
    exercise_muscle {
        text role "primario | secundario"
        numeric factor "1.0 | 0.5"
    }
    workout_session {
        uuid id PK "generado en el cliente"
        text label "Empuje, Pierna..."
        timestamptz started_at
        smallint session_rpe
    }
    exercise_set {
        uuid id PK
        text set_type "calentamiento | efectiva | backoff | dropset"
        numeric weight_kg
        smallint reps
        numeric rir
        text raw_input "60-8 r2"
    }
```

## Decisiones

**El ejercicio es una entidad, no un texto.** El problema del bloc de notas
("Press Plano Libre" un día, "banca" otro) se resuelve con un catálogo y una
tabla de alias. Cualquier forma de escribirlo apunta al mismo `exercise_id`, y
cuando escribes algo nuevo y confirmas la sugerencia, se guarda como alias
`aprendido` tuyo.

**Movimiento + material = ejercicio distinto.** Press banca con barra y en
multipower son dos ejercicios porque sus pesos no son comparables. Lo mismo
con una máquina de placas y una de discos (`maquina` / `maquina_discos`), o
con la versión a una mano y la bilateral de un ejercicio de polea.

**Los kilos de polea y máquina dependen del gimnasio.** Cada sesión guarda su
gimnasio (`workout_session.gym_id`) y el usuario tiene uno actual. En esos
materiales las sugerencias y récords sólo usan sesiones del gimnasio actual;
el historial se conserva entero.

**Una fila por serie.** `40-10/50-8/45-8` se convierte en tres filas. El 1RM
estimado, el volumen y la progresión salen de una consulta, sin trocear
strings. El texto original se guarda en `raw_input` para poder rastrear
errores del parser.

**UUID generados en el cliente.** La PWA debe funcionar sin cobertura. Las
sesiones se guardan con `PUT /api/sessions/{id}` sustituyendo la sesión
completa: reenviar lo mismo varias veces desde la cola offline no duplica
nada.

**Normalización y búsqueda en PostgreSQL.** `gym_normalize()` (unaccent +
minúsculas + sin signos) se usa en una columna generada, y `pg_trgm` da la
búsqueda difusa con índice GIN. No hace falta ningún servicio extra.

**Métricas como vistas, no como datos guardados.** `v_set_metrics`,
`v_exercise_progression` y `v_weekly_muscle_volume` calculan todo a partir de
las series, así que nunca se desincronizan.

- 1RM estimado (Epley): `peso × (1 + reps/30)`, sólo hasta 12 repeticiones.
- Volumen semanal: una serie efectiva cuenta 1 para el músculo primario y 0,5
  para cada secundario. Las de calentamiento no cuentan.
- Ejercicios con peso corporal: la carga real es el último peso corporal
  registrado más el lastre (o menos la asistencia).

**Medidas corporales en tabla ancha.** Son pocas, fijas y conocidas; una tabla
clave-valor complicaría las consultas y la validación sin aportar nada.

**Usuarios desde el principio.** Aunque la app sea personal, separar por
usuario permite tener un usuario demo con datos ficticios junto a los reales,
y añadir login más adelante sin migrar datos.
