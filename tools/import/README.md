# Importador de notas antiguas

Convierte años de entrenos apuntados en el bloc de notas del móvil
(`Press Plano Libre 40-10/50-8/45-8`, con el nombre escrito cada día de una
forma) en sesiones de gymApp, con cada serie en su fila y cada ejercicio
apuntando al catálogo.

Python 3.11+ sin dependencias externas (sólo la biblioteca estándar).

## Uso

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

# 3. Cargar (con el backend arrancado)
python -m gymimport cargar --simular        # escribe carga.json, no envía nada
python -m gymimport cargar --api http://localhost:8080
```

`datos-privados/` está en `.gitignore`: tus notas y lo que se genera a partir
de ellas nunca se suben al repositorio. Para probar sin datos reales está
[`ejemplos/notas_ficticias.txt`](ejemplos/notas_ficticias.txt).

### Qué entiende

| En las notas | Se interpreta como |
|---|---|
| `12/09/2023`, `12-09-23`, `2023-09-12`, `12/9`, `Lunes 12/9`, `2 de octubre`, `5 oct` | Cabecera de fecha: empieza una sesión |
| `14/9 Espalda` o `Espalda` en la línea siguiente | Etiqueta de la sesión |
| `Press Plano Libre 40-10/50-8/45-8` | Ejercicio con sus series (misma notación que la app) |
| `Press militar` y debajo `30-8/32,5-6` | Nombre y series en dos líneas |
| `65-6/65-5` debajo de un ejercicio | Más series del ejercicio anterior |
| `2023-03-12 pierna.txt` sin cabeceras | La fecha sale del nombre del fichero |

Las fechas sin año toman el último año visto (o `--anio 2022`) y cambian de año
al pasar de diciembre a enero. Se pueden pasar varios ficheros o una carpeta
con `.txt` (una nota por fichero). Lo que no se entiende no se descarta en
silencio: aparece en la sección de avisos del informe con su fichero y línea.

### Asignar los nombres (una sola vez)

`nombres.csv` tiene una fila por cada forma distinta de escribir un
ejercicio, con las que más se repiten y las pendientes arriba:

| texto | veces | sugerencia | similitud | ejercicio |
|---|---:|---|---:|---|
| ext triceps polea | 41 | Extensión de tríceps en polea | 0.78 | `ok` |
| press plano libre | 120 | Press banca con barra | 1.00 | Press banca con barra |
| abs bici | 3 | | | `ignorar` |

En `ejercicio` vale el nombre del catálogo o cualquiera de sus alias, `ok`
para aceptar la sugerencia o `ignorar`. Las coincidencias exactas con un alias
ya vienen rellenas. Al cargar, los nombres que asignaste a mano se guardan
también como alias aprendidos, así la app los reconoce cuando escribas igual
que antes.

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
| `catalog.py` | Lee el catálogo de la migración SQL y busca como el backend |
| `mapping.py` | `nombres.csv`: sugerencias y decisiones del usuario |
| `loader.py` | Construye las peticiones y las envía a la API |

Decisiones:

- **Misma gramática que la app.** Las notas antiguas y lo que escribas a
  diario se interpretan igual. `tests/test_paridad_java.py` compila el
  `NotationParser.java` real y compara las dos implementaciones con más de
  3.000 líneas generadas al azar.
- **Misma búsqueda que el backend.** `normalizar()` replica `gym_normalize()` y
  `similitud()` replica `similarity()` de pg_trgm (mismo umbral de 0,3), así que
  las sugerencias del importador coinciden con las del autocompletado.
- **Catálogo leído de la migración.** El análisis funciona sin el backend
  arrancado y no hay una segunda lista de ejercicios que mantener.
- **El humano decide lo dudoso.** Sólo se asignan solos los nombres que
  coinciden exactamente con un alias. Una similitud alta no basta: "press
  inclinado" y "press banca" se parecen mucho y no son el mismo ejercicio.
- **Importación idempotente.** Los ids de sesión, ejercicio y serie son UUID v5
  derivados de la fecha, y la API guarda con `PUT`. Puedes corregir las notas
  y volver a cargar: se sustituyen las sesiones de esos días, no se duplican.
- **Límites del backend comprobados antes de enviar** (40 ejercicios por
  sesión, 30 series por ejercicio, peso ≤ 1000 kg, RIR ≤ 10), con aviso.

## Tests

```bash
pip install pytest
python -m pytest
```

La prueba de paridad con Java se salta si no hay JDK instalado.
