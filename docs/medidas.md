# Medidas corporales

Pestaña **Cuerpo** de la PWA. Peso y perímetros cada cierto tiempo, con
gráficas, indicadores derivados y su relación con la fuerza.

## Registrar

- **⚖️ Peso**: un solo campo. Vacío muestra el último peso como sugerencia y
  los botones − / + parten de él, así que pesarse son dos o tres toques.
- **📏 Medidas**: las medidas que sigues (configurable en ⚙️: peso, cintura,
  pecho, brazo, muslo, cadera, hombros, cuello, antebrazo, gemelo, % grasa,
  altura). Junto a cada etiqueta se ve la diferencia con la última vez.
- Una fila por día. `PUT /api/body/measurements/{día}` sustituye ese día
  entero, así que la PWA manda siempre lo que ya había ese día más lo
  editado: apuntar sólo el peso no borra la cintura de esa mañana.
- Offline como las sesiones: se guarda en el móvil y va por la misma cola
  (clave `body:{día}`, se fusionan las ediciones del mismo día).
- Validación de plausibilidad en cliente y servidor (un peso de 764 kg es
  una errata de 76,4).

## Recordatorio suave

Dos contadores independientes: días desde el último pesaje y desde la
última medida de cinta, contra la frecuencia elegida (por defecto 7 y 14
días). Si toca, sale un aviso en la pestaña y un punto en el icono; nada de
notificaciones. Se calcula en el cliente (`src/body.js`), así funciona sin
conexión.

## Indicadores

| Indicador | Cómo | Por qué |
|---|---|---|
| Peso medio semanal | Media lunes–domingo (`v_weekly_body_weight`) | El peso diario baila ±1 kg por agua y comida |
| Tendencia | Pendiente por mínimos cuadrados de las últimas 4 medias semanales, en kg y % del peso por semana | Ver si el volumen/definición va al ritmo buscado (≈ +0,25–0,5 %/sem en volumen) |
| Lectura peso + cintura | Tendencia del peso cruzada con el cambio de cintura en 4 semanas | Sube el peso y no la cintura → probablemente músculo |
| IMC | peso / altura² | Con aviso: en quien entrena sobreestima |
| Cintura / altura | < 0,5 saludable | Mejor indicador de grasa abdominal que el IMC |
| Cintura / cadera | Referencia OMS | Reparto de la grasa |
| Fuerza relativa | Mejor 1RM estimado de la semana ÷ peso medio de esa semana (o el último conocido) | Si subes de peso, que la fuerza suba al menos igual |

La fuerza relativa sólo se calcula para básicos con peso libre (barra o
mancuernas, sin aislamientos): en una prensa o en gemelos el número no
significa nada.

El peso corporal ya se usaba antes en `v_set_metrics` para la carga real de
dominadas y fondos con lastre; ahora que se apunta, esas métricas son exactas.

## Modelo

`body_measurement` ya existía desde V1 (tabla ancha). V5 añade cuello,
hombros, antebrazo y gemelo, `body_settings` (una fila por usuario) y la vista
`v_weekly_body_weight`.
