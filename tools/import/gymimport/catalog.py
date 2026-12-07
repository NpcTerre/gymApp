"""Catálogo de ejercicios y búsqueda difusa, igual que en el backend.

* ``normalizar`` replica ``gym_normalize()`` de PostgreSQL (unaccent +
  minúsculas + sin signos + espacios colapsados).
* ``similitud`` replica ``similarity()`` de pg_trgm: trigramas por palabra,
  rellenando cada palabra con dos espacios delante y uno detrás.
* ``Catalogo.buscar`` sigue la misma estrategia que ``ExerciseSearchService``:
  primero coincidencia exacta de alias, si no similitud >= 0,3.

El catálogo se lee de la migración ``V2__catalogo_ejercicios.sql``, así el
importador funciona sin el backend arrancado y siempre usa los mismos alias.
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from pathlib import Path

from .dates import sin_tildes

MIN_SIMILITUD = 0.3
RAIZ_REPO = Path(__file__).resolve().parents[3]
MIGRACION_CATALOGO = RAIZ_REPO / "backend/src/main/resources/db/migration/V2__catalogo_ejercicios.sql"


def normalizar(texto: str) -> str:
    s = sin_tildes(texto).lower()
    s = re.sub(r"[^a-z0-9]+", " ", s)
    return re.sub(r"\s+", " ", s).strip()


def trigramas(texto: str) -> frozenset[str]:
    resultado: set[str] = set()
    for palabra in re.findall(r"[a-z0-9]+", normalizar(texto)):
        relleno = f"  {palabra} "
        resultado.update(relleno[i:i + 3] for i in range(len(relleno) - 2))
    return frozenset(resultado)


def similitud(a: str, b: str) -> float:
    ta, tb = trigramas(a), trigramas(b)
    if not ta or not tb:
        return 0.0
    comunes = len(ta & tb)
    return comunes / (len(ta) + len(tb) - comunes)


@dataclass(frozen=True)
class Ejercicio:
    nombre: str
    material: str
    musculo: str
    alias: tuple[str, ...] = field(default=(), compare=False)


@dataclass(frozen=True)
class Coincidencia:
    ejercicio: Ejercicio
    alias: str
    puntuacion: float

    @property
    def exacta(self) -> bool:
        return self.puntuacion >= 1.0


class Catalogo:
    def __init__(self, ejercicios: list[Ejercicio]):
        self.ejercicios = ejercicios
        self._por_alias: dict[str, Ejercicio] = {}
        for e in ejercicios:
            for a in (e.nombre, *e.alias):
                self._por_alias.setdefault(normalizar(a), e)
        self._trigramas = [(e, a, trigramas(a)) for e in ejercicios for a in (e.nombre, *e.alias)]

    def exacto(self, texto: str) -> Ejercicio | None:
        return self._por_alias.get(normalizar(texto))

    def buscar(self, texto: str, limite: int = 3) -> list[Coincidencia]:
        if e := self.exacto(texto):
            return [Coincidencia(e, texto, 1.0)]
        objetivo = trigramas(texto)
        if not objetivo:
            return []
        mejores: dict[str, Coincidencia] = {}
        for e, alias, tri in self._trigramas:
            comunes = len(objetivo & tri)
            if not comunes:
                continue
            p = comunes / (len(objetivo) + len(tri) - comunes)
            if p >= MIN_SIMILITUD and (e.nombre not in mejores or p > mejores[e.nombre].puntuacion):
                mejores[e.nombre] = Coincidencia(e, alias, p)
        return sorted(mejores.values(), key=lambda c: (-c.puntuacion, c.ejercicio.nombre))[:limite]


_LLAMADA = re.compile(r"seed_exercise\((.*?)\);", re.S)
_LITERAL = re.compile(r"'((?:[^']|'')*)'")


def cargar_sql(ruta: Path = MIGRACION_CATALOGO) -> Catalogo:
    """Lee las llamadas ``seed_exercise(nombre, material, patrón, carga,
    unilateral, primario, secundarios, alias)`` de la migración."""
    sql = Path(ruta).read_text(encoding="utf-8")
    ejercicios = []
    for llamada in _LLAMADA.finditer(sql):
        literales = [s.replace("''", "'") for s in _LITERAL.findall(llamada.group(1))]
        if len(literales) != 7:  # nombre, material, patrón, carga, primario, secundarios, alias
            continue
        nombre, material, _, _, primario, _, alias = literales
        lista = tuple(a.strip().strip('"') for a in alias.strip("{}").split(",") if a.strip())
        ejercicios.append(Ejercicio(nombre, material, primario, lista))
    if not ejercicios:
        raise ValueError(f"No se ha encontrado ningún ejercicio en {ruta}")
    return Catalogo(ejercicios)
