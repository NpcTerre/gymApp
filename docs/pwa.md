# PWA (frontend)

Carpeta [`frontend/`](../frontend). Objetivo de diseño: **apuntar una serie en
menos de 10 segundos**, con o sin cobertura en el gimnasio.

## Cómo se apunta una serie

1. **Repetir sesión.** En la pantalla de inicio aparecen tus etiquetas
   ("Torso", "Pierna"…) con la fecha de la última vez. Un toque y la sesión
   arranca con los mismos ejercicios, pesos y repeticiones como *plan*
   (series con borde discontinuo, "previsto").
2. **Un toque por serie.** El editor ya viene relleno con la siguiente serie
   prevista. Si la hiciste igual, pulsas `✓ Serie N · 60 kg × 8` y listo.
   Si cambió algo, `+`/`−` (2,5 kg / 1 rep) o tocas el número y lo escribes.
   El RIR es opcional (un toque en 0‑4+).
3. **Corregir.** Tocar una serie hecha la abre para editarla o borrarla.
4. **Siguiente ejercicio automático.** Al apuntar la última serie prevista se
   abre el siguiente ejercicio.
5. **Ejercicio nuevo.** `＋ Ejercicio` abre el buscador: sin escribir nada
   salen tus recientes; al escribir, busca en el catálogo guardado en el móvil
   (alias incluidos, sin tildes). Si no encuentra nada y hay red, pide al
   servidor la búsqueda difusa ("pres plano libr"), y lo que escribiste se
   guarda como alias tuyo. Si ya lo habías hecho antes, el plan es lo de la
   última vez.
6. **Texto rápido.** `✎ Texto rápido` acepta la notación del bloc de notas
   (`Press Plano Libre 40-10/50-8/45-8`). La interpreta el servidor y se revisa
   antes de añadirla: ejercicio reconocido, otros candidatos, series y avisos.

7. **Orden de los ejercicios.** Se arrastran desde los puntos de la izquierda;
   si se tocan sin arrastrar salen los botones Primero, Subir y Bajar. Al añadir
   uno se elige si va al principio, tras el actual o al final.

El tiempo de entreno, el de descanso desde la última serie y las series hechas
están siempre en la cabecera mientras hay una sesión en curso, también en las
otras pestañas y con un panel abierto. En cada ejercicio aparece además "Última
vez: 60×8 ×2, 57,5×7".

**Máximo 3 horas.** Si se olvida pulsar *Terminar*, el entreno se cierra solo a
las 3 horas de empezar (o al volver a abrir la app, si estaba cerrada). Las
series hechas se guardan y la duración llega hasta la última serie, nunca más
de 3 horas; si no había ninguna serie, se descarta. Al volver, la pantalla de
inicio lo avisa. El servidor aplica el mismo tope a la hora de fin.

El arrastre (`src/drag-reorder.js`) usa Pointer Events, sin librerías: sólo el
asa captura el gesto, así que deslizar la lista sigue funcionando. Las cuentas
de posiciones están en `src/reorder.js`, con tests.

## Offline

| Qué | Cómo |
|---|---|
| Abrir la app sin red | `public/sw.js` (escrito a mano, sin Workbox) guarda el HTML, JS, CSS e iconos al instalarse |
| Ver historial y gráficas sin red | El service worker sirve las lecturas `GET /api/...` desde la red y, si falla, desde la última respuesta guardada |
| Buscar ejercicios sin red | `GET /api/exercises/catalog` se guarda en `localStorage` y se busca en el móvil (`src/search.js`) |
| Repetir sesión sin red | Se construye en el cliente a partir del historial guardado |
| Guardar sin red | Cola de envíos (`src/outbox.js`) en `localStorage` |

### La cola de envíos

Cada cambio de la sesión en curso se encola como `PUT /api/sessions/{id}` con
la sesión **completa**. Como el endpoint es idempotente y los UUID se generan
en el móvil:

- Las operaciones con la misma clave se **fusionan**: si apuntas 5 series sin
  cobertura, sólo queda el último PUT.
- Reenviar no duplica nada, así que se puede reintentar sin miedo.
- `2xx` se quita; `4xx` pasa a "con error" (se ve en Historial y no bloquea
  al resto); `5xx` o sin red: se para y se reintenta (al volver la conexión,
  al volver a la app y cada 30 s), conservando el orden.
- Si llega una versión nueva mientras se envía la anterior, se identifica por
  un número de secuencia y no se pierde.

Descartar una sesión ya enviada encola un `DELETE` con la misma clave, que
sustituye al PUT pendiente.

## Por qué este stack

- **Preact + Vite, JavaScript sin TypeScript.** 16 KB comprimido. Componentes
  con hooks, como React, pero sin capas extra. Fácil de seguir viniendo de Java.
- **La lógica no está en los componentes.** `session.js`, `outbox.js`,
  `search.js` y `chart-scale.js` son funciones puras con tests (Vitest), sin
  navegador. Los componentes sólo pintan y llaman a esas funciones.
- **Gráfica en SVG a mano** (`LineChart.jsx`), una serie y un eje, con
  tooltip al tocar y vista de tabla. Sin librería de gráficos.
- **`localStorage` en vez de IndexedDB.** Una sesión ocupa pocos KB; así todo
  es síncrono y más simple. Si algún día se guarda mucho más, se cambia
  `storage.js` y nada más.

## Desarrollo

```bash
cd frontend
npm install
npm run dev        # http://localhost:5173, /api se reenvía a localhost:8080
npm test           # tests de la lógica
npm run build      # dist/ para producción
npm run preview    # sirve dist/ con service worker (probar offline)
```

`VITE_API_URL` permite servir la PWA en otro dominio que la API; en ese caso
el backend necesita `APP_CORS_ORIGINS=https://tu-dominio`.

### Probar en el móvil

El service worker y la instalación sólo funcionan con HTTPS (o `localhost`).
Por la wifi de casa (`npm run dev` y abrir `http://IP-del-PC:5173` en el
móvil) la app funciona, pero sin modo offline ni "Añadir a pantalla de
inicio" como app. Para usarla de verdad a diario está desplegada con HTTPS y
login: ver [despliegue.md](despliegue.md).

## Login y modo offline

- Si ya entraste alguna vez, la app abre directamente con lo guardado, aunque
  no haya red. El login sólo se pide cuando el servidor responde 401.
- Un 401 en la cola de envíos **no** se trata como error del dato: la cola se
  para y conserva todo hasta volver a entrar (`src/outbox.js`).
- El token va en una cookie HttpOnly que el JavaScript no ve; el móvil sólo
  guarda tu nombre de usuario (`src/session-auth.js`).
- `/api/auth/*` nunca se sirve desde la caché del service worker.
- Cerrar sesión (en Historial) borra los datos del móvil; si hay cambios sin
  enviar, pide confirmación.
