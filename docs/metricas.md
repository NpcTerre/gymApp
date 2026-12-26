# Métricas y sugerencias de carga

Pestaña **Progreso** de la PWA, con dos vistas:

- **Semana**: objetivo de entrenamiento, series efectivas por músculo frente a
  su objetivo y qué toca en cada ejercicio la próxima vez.
- **Por ejercicio**: gráfica de progresión, sugerencia, rango de repeticiones
  y récords.

## Objetivo

| Objetivo | Series por músculo y semana | Reps en básicos | Reps en aislamiento |
|---|---|---|---|
| Hipertrofia (por defecto) | 10–20 | 6–10 | 8–12 |
| Fuerza | 6–10 | 3–6 | 6–10 |
| Mantenimiento | 4–8 | 6–10 | 8–12 |

Los valores por defecto viven en `TrainingGoal.java`, no en la base de datos:
se pueden afinar sin migración. Lo que guarda la base de datos
(`V6__objetivos_entrenamiento.sql`) es sólo lo que eliges o personalizas:

- `training_settings`: objetivo y **zonas delicadas** (hombro, rodilla,
  lumbar, codo).
- `muscle_volume_target`: otro rango de series para un músculo concreto.
- `exercise_rep_range`: otro rango de repeticiones o incremento para un
  ejercicio.

Un ejercicio es "básico" salvo que su patrón sea `aislamiento` o `core`.

## Volumen por músculo

Sale de la vista `v_weekly_muscle_volume` (V3): una serie que no sea de
calentamiento cuenta 1 para el músculo principal y 0,5 para cada secundario.
El panel enseña una semana (lunes a domingo, hora de Madrid) o la media de
cuatro, y marca cada músculo como *sin series*, *por debajo*, *en objetivo* o
*por encima*.

## Sugerencias de carga

Reglas en [`LoadProgression.java`](../backend/src/main/java/com/npcterre/gymapp/training/LoadProgression.java),
sin Spring ni base de datos, con un test por regla. Gana la primera que encaja:

1. **Retomar tras un parón** (más de 4 semanas sin hacer el ejercicio): se
   vuelve con el 90 % del último peso de trabajo si han pasado hasta 3 meses,
   el 80 % hasta 6 meses y el 60 % si es más. Si el ejercicio carga una zona
   marcada como delicada, un 10 % menos y el aviso de parar si hay dolor.
2. **Caída de rendimiento**: el 1RM estimado de las dos últimas sesiones más
   de un 5 % por debajo del mejor de las cuatro anteriores → descarga del 10 %.
   Una sola sesión mala no cuenta (exámenes, mal sueño...).
3. **Por debajo del rango**: la primera vez se repite el peso; dos sesiones
   seguidas, se baja un incremento.
4. **Doble progresión**: todas las series con el peso de trabajo en la parte
   alta del rango y RIR ≥ 2 → se sube un incremento y se vuelve al mínimo del
   rango. Si llegaste pero con RIR < 2, se consolida.
5. **Dentro del rango**: mismo peso, una repetición más.

Detalles:

- **Peso de trabajo**: la serie más pesada que no sea de calentamiento. En
  una pirámide (`40-10/50-8/45-8`) decide la de 50 kg, y al aplicar la
  sugerencia las demás series se mueven lo mismo para conservar la forma.
- **RIR ausente**: casi todas las notas antiguas no lo tienen. Sin RIR se
  aplica la doble progresión clásica (llegar arriba del rango basta), con
  confianza *media* y el aviso de repetir el peso si fuiste al fallo. Si hay
  RIR en algunas series, manda el que hay.
- **Tras un parón sólo cuentan las sesiones nuevas.** Los pesos de antes no
  se usan para progresar, sólo como techo de la **recalibración**: mientras
  estés por debajo del 90 % del peso de antes del parón y las series salgan
  holgadas (RIR ≥ 3 en todas), se sube un 10 % por sesión (un 5 % en zonas
  delicadas) en lugar de un incremento. Por eso conviene apuntar el RIR al
  volver.
- **Incremento** según el material: 2,5 kg (barra, multipower, polea), 2 kg
  (mancuernas), 5 kg (máquina), 4 kg (kettlebell). Se cambia por ejercicio.
- **Peso corporal**: con lastre, subir es añadir lastre; en la asistida,
  subir es quitar asistencia.
- **Ejercicios asistidos** (dominadas asistidas, curl nórdico): el peso
  apuntado es ayuda, así que menos kilos es mejor en sugerencias, récords,
  gráfica de asistencia y avisos. Al llegar a 0 kg se suman repeticiones.

En la PWA, las sugerencias se piden al servidor cada vez que la cola de envíos
se vacía y se guardan en el móvil, así que al **repetir sesión** el plan ya
sale con el peso sugerido aunque no haya cobertura. Si en el móvil hay una
sesión más nueva que la que usó el servidor (apuntada sin red), esa
sugerencia se descarta. La sugerencia y el récord se guardan en el borrador al
empezar, para que no cambien a mitad de sesión cuando el servidor recibe las
series de hoy.

## Récords

Por ejercicio: mejor 1RM estimado (Epley, hasta 12 repeticiones), serie más
pesada, sesión con más volumen y el mayor peso movido para al menos 1, 3, 5,
8, 10, 12 y 15 repeticiones. Al apuntar una serie que supera el 1RM estimado o
el peso máximo aparece un aviso de récord con carga externa; en los asistidos
el récord es la serie con menos asistencia. En dominadas o fondos con lastre
no se avisa, porque la carga real depende del peso corporal.

## Calentamiento y cambio de gimnasio

- **Ejercicios de calentamiento** (rotaciones del manguito rotador en polea o
  con banda): se apuntan y salen en el historial, pero sus series nunca son
  efectivas. No suman al volumen, no tienen récords ni sugerencia de carga, y
  el manguito rotador no aparece en el panel de volumen.
- **Gimnasio de cada sesión.** Una sesión nueva se guarda en el gimnasio
  actual. En poleas, máquinas (de placas o de discos) y multipower los kilos
  no se comparan entre gimnasios, así que las sugerencias y los récords de
  esos ejercicios sólo miran las sesiones del gimnasio actual (columna
  `comparable_here` de `v_set_metrics`). Barra, mancuernas y peso corporal
  siguen usando todo el historial. Nada se borra: las gráficas de progreso
  muestran todas las sesiones. Al indicar el gimnasio se puede dar una fecha
  "desde" para pasar a él las sesiones ya apuntadas allí.

## API

| Método | Ruta | Para qué |
|---|---|---|
| GET/PUT | `/api/training/settings` | Objetivo, zonas delicadas y series objetivo de cada músculo |
| PUT/DELETE | `/api/training/muscles/{code}/target` | Personalizar (o volver al defecto) las series de un músculo |
| PUT/DELETE | `/api/training/exercises/{id}/rep-range` | Personalizar rango de repeticiones e incremento |
| GET | `/api/training/load-suggestions[/{exerciseId}]` | Sugerencia para la próxima sesión |
| PUT/DELETE | `/api/training/gym` | Gimnasio actual (`{name, since?}`); la lista sale en `/api/training/settings` |
| GET | `/api/metrics/muscle-volume?weeks=12` | Series por músculo y semana con su objetivo |
| GET | `/api/metrics/records` | Récords de cada ejercicio |
| GET | `/api/metrics/records/{exerciseId}/reps` | Récords por repeticiones |
