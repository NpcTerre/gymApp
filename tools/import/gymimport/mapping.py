"""Tabla de nombres: cada forma distinta de escribir un ejercicio en las notas,
con la sugerencia del catálogo y la decisión del usuario.

Se guarda como ``nombres.csv`` (separador ``;`` y BOM para que Excel en
español lo abra bien). En la columna ``ejercicio`` se pone:

  * el nombre de un ejercicio del catálogo, o cualquiera de sus alias;
  * ``ok`` para aceptar la sugerencia;
  * ``ignorar`` para no importar esas líneas;
  * nada, si aún está pendiente.

Cada fila es un nombre dentro de una rutina (el título de la nota): el mismo
mote puede ser otro ejercicio en otra rutina ("multi" es press banca en
multipower el día de empuje y press militar en multipower el de hombro).

Al volver a analizar las notas, las decisiones ya tomadas se conservan: cada
nombre se asigna una sola vez.
"""

from __future__ import annotations

import csv
from collections import Counter
from dataclasses import dataclass
from datetime import date
from pathlib import Path

from .catalog import Catalogo, Ejercicio, normalizar
from .notes import Sesion

COLUMNAS = ["rutina", "texto", "veces", "primera_vez", "ultima_vez", "ejemplo",
            "sugerencia", "similitud", "otras", "ejercicio"]
ACEPTAR = "ok"
IGNORAR = "ignorar"


@dataclass
class Fila:
    texto: str
    veces: int
    primera_vez: str
    ultima_vez: str
    ejemplo: str
    sugerencia: str = ""
    similitud: str = ""
    otras: str = ""
    ejercicio: str = ""
    rutina: str = ""

    @property
    def clave(self) -> str:
        return clave(self.rutina, self.texto)


def clave(rutina: str | None, texto: str) -> str:
    return f"{normalizar(rutina or '')}|{normalizar(texto)}"


@dataclass(frozen=True)
class Ignorado:
    pass


IGNORADO = Ignorado()
Decision = Ejercicio | Ignorado | None


def construir(sesiones: list[Sesion], catalogo: Catalogo, anteriores: list[Fila] | None = None) -> list[Fila]:
    """Agrupa los nombres de las notas, sugiere un ejercicio para cada uno y
    conserva las decisiones de un ``nombres.csv`` anterior."""
    textos: dict[str, Counter[str]] = {}
    fechas: dict[str, list[date]] = {}
    ejemplos: dict[str, str] = {}
    rutinas: dict[str, str] = {}
    for s in sesiones:
        for e in s.ejercicios:
            k = clave(s.rutina, e.texto)
            textos.setdefault(k, Counter())[e.texto] += 1
            fechas.setdefault(k, []).append(s.fecha)
            ejemplos.setdefault(k, e.raw)
            rutinas[k] = s.rutina or ""

    decididas = {f.clave: f.ejercicio for f in (anteriores or []) if f.ejercicio.strip()}
    filas = []
    for k, contador in textos.items():
        texto = contador.most_common(1)[0][0]
        candidatos = catalogo.buscar(texto, limite=3)
        fila = Fila(texto, sum(contador.values()), min(fechas[k]).isoformat(),
                    max(fechas[k]).isoformat(), ejemplos[k][:120], rutina=rutinas[k])
        if candidatos:
            mejor = candidatos[0]
            fila.sugerencia = mejor.ejercicio.nombre
            fila.similitud = f"{mejor.puntuacion:.2f}"
            fila.otras = " | ".join(f"{c.ejercicio.nombre} ({c.puntuacion:.2f})" for c in candidatos[1:])
            if mejor.exacta:
                fila.ejercicio = mejor.ejercicio.nombre
        fila.ejercicio = decididas.get(k, fila.ejercicio)
        filas.append(fila)
    # Primero lo pendiente y lo más frecuente: es lo que más merece la pena revisar.
    return sorted(filas, key=lambda f: (bool(f.ejercicio), -f.veces, f.rutina, f.texto))


def decidir(fila: Fila, catalogo: Catalogo) -> tuple[Decision, str | None]:
    """Interpreta la columna ``ejercicio``. Devuelve la decisión y un error si
    el valor no corresponde a nada del catálogo."""
    valor = fila.ejercicio.strip()
    if not valor:
        return None, None
    if valor.lower() == IGNORAR:
        return IGNORADO, None
    if valor.lower() == ACEPTAR:
        valor = fila.sugerencia
        if not valor:
            return None, f'"{fila.texto}": pone "ok" pero no hay sugerencia'
    ejercicio = catalogo.exacto(valor)
    if ejercicio is None:
        sugerencias = ", ".join(c.ejercicio.nombre for c in catalogo.buscar(valor, 3)) or "ninguna"
        return None, f'"{fila.texto}": "{valor}" no está en el catálogo (¿quizá {sugerencias}?)'
    return ejercicio, None


def decisiones(filas: list[Fila], catalogo: Catalogo) -> tuple[dict[str, Decision], list[str]]:
    resultado: dict[str, Decision] = {}
    errores: list[str] = []
    for fila in filas:
        decision, error = decidir(fila, catalogo)
        resultado[fila.clave] = decision
        if error:
            errores.append(error)
    return resultado, errores


def guardar(filas: list[Fila], ruta: Path) -> None:
    with open(ruta, "w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=COLUMNAS, delimiter=";")
        w.writeheader()
        for fila in filas:
            w.writerow({c: getattr(fila, c) for c in COLUMNAS})


def leer(ruta: Path) -> list[Fila]:
    if not Path(ruta).exists():
        return []
    with open(ruta, encoding="utf-8-sig", newline="") as f:
        muestra = f.read(2048)
        f.seek(0)
        delimitador = ";" if muestra.count(";") >= muestra.count(",") else ","
        filas = []
        for r in csv.DictReader(f, delimiter=delimitador):
            if not (r.get("texto") or "").strip():
                continue
            filas.append(Fila(
                texto=r["texto"], veces=int(r.get("veces") or 0),
                primera_vez=r.get("primera_vez") or "", ultima_vez=r.get("ultima_vez") or "",
                ejemplo=r.get("ejemplo") or "", sugerencia=r.get("sugerencia") or "",
                similitud=r.get("similitud") or "", otras=r.get("otras") or "",
                ejercicio=r.get("ejercicio") or "", rutina=r.get("rutina") or ""))
        return filas
