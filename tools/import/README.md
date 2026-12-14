# Importador de notas antiguas

Convierte años de entrenos apuntados en el bloc de notas del móvil
(`Press Plano Libre 40-10/50-8/45-8`, con el nombre escrito cada día de una
forma) en sesiones de gymApp, con cada serie en su fila y cada ejercicio
apuntando al catálogo.

Python 3.11+ sin dependencias externas (sólo la biblioteca estándar).

## Desde la app (cualquier cuenta)

Sin instalar nada: **Historial → Importar notas antiguas**. Se pegan las notas
(o se eligen ficheros `.txt`/`.md`), se ve una vista previa con cada nombre
asignado a un ejercicio del catálogo y se importa en la cuenta con la que se ha
entrado. Se puede deshacer desde el mismo sitio.

El backend usa un port a Java de este importador
(`backend/.../notesimport`: `NoteDates`, `NoteDialect`, `NotesReader`) que da
el mismo resultado línea a línea, y además entiende notas escritas en frases:

| En las notas | Se interpreta como |
|---|---|
| `Día 1 14/03/2026: Empuje (Pecho, Hombro)` | Fecha, etiqueta "Empuje" y nota |
| `Press plano (Banca o Mancuernas): 3 series x 6-10 reps.` | Plan: sólo cuenta el nombre |
| `- Registro: primera serie 12 reps con 35kg, segunda serie 10 reps con 40kg` | `35-12/40-10` |
| `- Registro: 30 kg y 10reps en las tres series` | `30-10` ×3 |
| `- Registro: 18 kg. Primera serie 15reps, segunda serie 12, tercera serie` | `18-15/18-12` y una serie sin repeticiones (no se importa) |

Las sesiones del propietario tienen los mismos ids que las de este importador
(una importación sustituye a la otra y `deshacer` borra las dos); las de otras
cuentas llevan su id de usuario en la clave.

## Uso (línea de comandos)

```bash
cd tools/import

# 1. Analizar: no toca la base de datos
python -m gymimport analizar ~/Descargas/notas-gym.txt
#    -> datos-privados/importacion/sesiones.json   lo que se ha entendido
#    -> datos-privados/importacion/nombres.csv     cada nombre distinto + sugerencia
#    -> datos-privados/importacion/informe.md      resumen, pendientes y avisos

# 2. Revisar nombres.csv (Excel/LibreOffice) y volver a analizar hasta que no
#    quede nada pendiente. Las decisiones se conservan entre ejecuciones.
python -m gymimport analizar ~/Descargas/notas-gym.txt

# 3. Cargar (con el backend arrancado). Pide la contraseña de la app.
python -m gymimport cargar --simular        # escribe carga.json, no envía nada
python -m gymimport cargar --api http://localhost:8080 --usuario dev        # local, contraseña dev
python -m gymimport cargar --api https://gymapp-xxxx.onrender.com --usuario daniel   # desplegada
```

### Deshacer una importación

Si algo salió mal (por ejemplo, un `--anio` equivocado), `deshacer` borra del
backend **sólo** las sesiones que creó el importador y deja intactas las que
apuntaste desde la app:

```bash
python -m gymimport deshacer --api https://gymapp-xxxx.onrender.com --usuario daniel
python -m gymimport analizar ~/Descargas/notas --anio 2024   # corregido
python -m gymimport cargar --api https://gymapp-xxxx.onrender.com --usuario daniel
```

Una sesión cuenta como importada sólo si cumple las dos cosas: su id es un
UUID v5 (los que genera el importador; la app usa v4 aleatorios) y sus notas
empiezan por "Importada de las notas antiguas". Antes de borrar dice cuántas
son y entre qué fechas, y pide confirmación. No depende de `sesiones.json`,
así que funciona aunque ya hayas vuelto a analizar con otro año.

`datos-privados/` está en `.gitignore`: tus notas y lo que se genera a partir
de ellas nunca se suben al repositorio. Para probar sin datos reales está
[`ejemplos/notas_ficticias.txt`](ejemplos/notas_ficticias.txt).

### Qué entiende

Estructura de la nota:

| En las notas | Se interpreta como |
|---|---|
| `# Empuje` (título de la nota) | Rutina: etiqueta de todas sus sesiones |
| `12/09/2023`, `12/9`, `Lunes 12/9`, `2 de octubre`, `5 oct`, `Pierna B 8 diciembre` | Fecha: empieza una sesión |
| `10 noviembre multi 10/20/40-8` | Fecha y primer ejercicio en la misma línea |
| `14/9 Espalda`, `Calentamiento`, `(vuelta de vacaciones)` | Etiqueta o notas de la sesión |
| `Press militar` y debajo `30-8/32,5-6` | Nombre y series en dos líneas |
| `65-6/65-5` debajo de un ejercicio | Más series del ejercicio anterior |
| Bloque tras una línea en blanco que no empieza con fecha | No se mezcla con la sesión anterior: aviso |
| `2023-03-12 pierna.txt` sin cabeceras | La fecha sale del nombre del fichero |

Series ([`dialecto.py`](gymimport/dialecto.py)), además de toda la notación de la app:

| En las notas | Se interpreta como |
|---|---|
| `Multi 0/10/20/40-8/40-6` | Números sueltos antes de la primera serie: calentamiento (sin reps, no se importa) |
| `Dominadas 10/8/7` | Sólo números: repeticiones con peso corporal, como en la app |
| `32’5-6`, `32'5-6`, `32,5-6` | Coma o apóstrofo decimal |
| `80-9’5` | Media repetición: cuentan 9 completas |
| `50-12-2p`, `-3a`, `-2ay`, `-4ayuda`, `50-12p` | Parciales y ayudas: no cambian las repeticiones, quedan en `raw_input` |
| `40-9d25-8d`, `60-8-45-7-30-7` | Drop set: series de tipo `dropset` |
| `60-10(me dolía el codo)` | Comentario: va a las notas del ejercicio |
| `50-` | Serie sin repeticiones apuntadas: no se importa, se cuenta |
| `Katana20-10`, `20–9`, `20~9` | Nombre pegado, guiones raros |
| `Tríceps V Bi serie laterales 65-10 10-12/65-8 10-10` | Superserie: dos ejercicios |

Las fechas sin año toman el último año visto (o `--anio 2025`) y cambian de año
al pasar de diciembre a enero. Se pueden pasar varios ficheros o una carpeta
con `.txt`/`.md` (una nota por fichero). Lo que no se entiende no se descarta en
silencio: aparece en la sección de avisos del informe con su fichero y línea.

### Asignar los nombres (una sola vez)

`nombres.csv` tiene una fila por cada forma distinta de escribir un
ejercicio **dentro de cada rutina**, con las pendientes y las que más se
repiten arriba:

| rutina | texto | veces | sugerencia | similitud | ejercicio |
|---|---|---:|---|---:|---|
| Empuje | ext triceps polea | 41 | Extensión de tríceps en polea | 0.78 | `ok` |
| Empuje | multi | 30 | Press banca en multipower | 0.50 | Press banca en multipower |
| Hombro | multi | 12 | Press banca en multipower | 0.50 | Press militar en multipower |
| Pierna | abs bici | 3 | | | `ignorar` |

La rutina importa porque el mismo mote puede ser otro ejercicio en otro día
("multi" es press banca el día de empuje y press militar el de hombro).

En `ejercicio` vale el nombre del catálogo o cualquiera de sus alias, `ok`
para aceptar la sugerencia o `ignorar`. Las coincidencias exactas con un alias
ya vienen rellenas. Al cargar, los nombres que asignaste a mano se guardan
también como alias aprendidos, así la app los reconoce cuando escribas igual
que antes. Si un mote significa cosas distintas según la rutina, no se
aprende: sería ambiguo.

## Cómo funciona

```
notas.txt ─► notes (fechas + notation) ─► sesiones.json
                                              │
                catálogo (V2__catalogo.sql) ──┼─► mapping ─► nombres.csv ◄─ tú
                                              ▼
                              loader ─► POST /api/exercises/{id}/aliases
                                     └► PUT  /api/sessions/{id}
```

| Módulo | Qué hace |
|---|---|
| `notation.py` | Port del `NotationParser.java` del backend, regla a regla |
| `dates.py` | Detecta cabeceras de fecha sin confundirlas con series (`10/8/7`, `60-8`) |
| `notes.py` | Recorre las notas y arma sesiones, ejercicios y avisos |
| `dialecto.py` | Notación libre de las notas (calentamientos, parciales, drop sets...) sobre la de la app |
| `catalog.py` | Lee el catálogo de las migraciones SQL y busca como el backend |
| `mapping.py` | `nombres.csv`: sugerencias y decisiones del usuario |
| `loader.py` | Construye las peticiones y las envía a la API |

Decisiones:

- **Misma gramática que la app, más un dialecto encima.** `notation.py` es un
  port exacto de `NotationParser.java`: `tests/test_paridad_java.py` compila el
  parser real y compara las dos implementaciones con más de 3.000 líneas
  generadas al azar. Lo que sólo aparece en las notas antiguas (calentamientos
  sueltos, parciales, drop sets) vive aparte en `dialecto.py`, así la app no
  hereda ambigüedades que no necesita.
- **Misma búsqueda que el backend.** `normalizar()` replica `gym_normalize()` y
  `similitud()` replica `similarity()` de pg_trgm (mismo umbral de 0,3), así que
  las sugerencias del importador coinciden con las del autocompletado.
- **Catálogo leído de las migraciones.** `V4__catalogo_ampliado.sql` añade lo
  que faltaba al probar con notas reales (laterales en máquina, katana,
  bayesiano, pendular...). Sólo vocabulario genérico: los motes personales
  se asignan en `nombres.csv` y se guardan como alias del usuario.
  El importador funciona sin el backend arrancado y no hay una segunda lista
  de ejercicios que mantener. Un test comprueba que ningún alias apunta a
  dos ejercicios (la migración fallaría por el índice único).
- **El humano decide lo dudoso.** Sólo se asignan solos los nombres que
  coinciden exactamente con un alias. Una similitud alta no basta: "press
  inclinado" y "press banca" se parecen mucho y no son el mismo ejercicio.
- **Importación idempotente.** Los ids de sesión, ejercicio y serie son UUID v5
  derivados de la fecha y la rutina, y la API guarda con `PUT`. Puedes corregir las notas
  y volver a cargar: se sustituyen las sesiones de esos días, no se duplican.
- **Límites del backend comprobados antes de enviar** (40 ejercicios por
  sesión, 30 series por ejercicio, peso ≤ 1000 kg, RIR ≤ 10), con aviso.

## Tests

```bash
pip install pytest
python -m pytest
```

La prueba de paridad con Java se salta si no hay JDK instalado.
