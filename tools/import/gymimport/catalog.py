"""Catálogo de ejercicios y búsqueda difusa, igual que en el backend.

* ``normalizar`` replica ``gym_normalize()`` de PostgreSQL (unaccent +
  minúsculas + sin signos + espacios colapsados).
* ``similitud`` replica ``similarity()`` de pg_trgm: trigramas por palabra,
  rellenando cada palabra con dos espacios delante y uno detrás.
* ``Catalogo.buscar`` sigue la misma estrategia que ``ExerciseSearchService``:
  primero coincidencia exacta de alias, si no similitud >= 0,3.

El catálogo se lee de las migraciones de Flyway (``seed_exercise`` y
``add_aliases``), así el importador funciona sin el backend arrancado y
siempre usa los mismos alias.
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from pathlib import Path

from .dates import sin_tildes

MIN_SIMILITUD = 0.3
RAIZ_REPO = Path(__file__).resolve().parents[3]
MIGRACIONES = RAIZ_REPO / "backend/src/main/resources/db/migration"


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

    def alias_repetidos(self) -> dict[str, set[str]]:
        """Alias normalizados que apuntan a más de un ejercicio (en la base de
        datos lo impide un índice único y la migración fallaría)."""
        destinos: dict[str, set[str]] = {}
        for e in self.ejercicios:
            for a in (e.nombre, *e.alias):
                destinos.setdefault(normalizar(a), set()).add(e.nombre)
        return {a: n for a, n in destinos.items() if len(n) > 1}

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


_LLAMADA = re.compile(r"SELECT\s+pg_temp\.(seed_exercise|add_aliases|move_aliases|rename_exercise)\((.*?)\);", re.S)
_LITERAL = re.compile(r"'((?:[^']|'')*)'")


def _array(literal: str) -> tuple[str, ...]:
    return tuple(a.strip().strip('"') for a in literal.strip("{}").split(",") if a.strip())


def _version(ruta: Path) -> tuple[int, ...]:
    m = re.match(r"V(\d+(?:[._]\d+)*)__", ruta.name)
    return tuple(int(x) for x in re.split(r"[._]", m.group(1))) if m else (0,)


def cargar_sql(ruta: Path = MIGRACIONES) -> Catalogo:
    """Lee el catálogo de las migraciones (una carpeta o un fichero), en orden
    de versión: ``seed_exercise(nombre, material, patrón, carga, unilateral,
    primario, secundarios, alias)`` crea un ejercicio, ``add_aliases(nombre,
    alias)`` le añade alias, ``move_aliases(origen, destino, alias)`` los
    pasa de un ejercicio a otro y ``rename_exercise(antiguo, nuevo)`` le
    cambia el nombre (el antiguo se queda como alias)."""
    ruta = Path(ruta)
    ficheros = sorted(ruta.glob("V*__*.sql"), key=_version) if ruta.is_dir() else [ruta]
    ejercicios: dict[str, Ejercicio] = {}
    for f in ficheros:
        for funcion, args in _LLAMADA.findall(f.read_text(encoding="utf-8")):
            literales = [s.replace("''", "'") for s in _LITERAL.findall(args)]
            if funcion == "seed_exercise" and len(literales) == 7:
                nombre, material, _, _, primario, _, alias = literales
                ejercicios[nombre] = Ejercicio(nombre, material, primario, _array(alias))
            elif funcion == "add_aliases" and len(literales) == 2:
                nombre, alias = literales
                if nombre not in ejercicios:
                    raise ValueError(f"{f.name}: add_aliases de un ejercicio que no existe: {nombre}")
                e = ejercicios[nombre]
                ejercicios[nombre] = Ejercicio(e.nombre, e.material, e.musculo, e.alias + _array(alias))
            elif funcion == "move_aliases" and len(literales) == 3:
                origen, destino, alias = literales
                for n in (origen, destino):
                    if n not in ejercicios:
                        raise ValueError(f"{f.name}: move_aliases de un ejercicio que no existe: {n}")
                mover = {normalizar(a) for a in _array(alias)}
                o, d = ejercicios[origen], ejercicios[destino]
                if not mover <= {normalizar(a) for a in o.alias}:
                    raise ValueError(f"{f.name}: move_aliases de alias que {origen} no tiene: {alias}")
                ejercicios[origen] = Ejercicio(o.nombre, o.material, o.musculo,
                                               tuple(a for a in o.alias if normalizar(a) not in mover))
                ejercicios[destino] = Ejercicio(d.nombre, d.material, d.musculo,
                                                d.alias + tuple(a for a in _array(alias)))
            elif funcion == "rename_exercise" and len(literales) == 2:
                antiguo, nuevo = literales
                if antiguo not in ejercicios:
                    raise ValueError(f"{f.name}: rename_exercise de un ejercicio que no existe: {antiguo}")
                e = ejercicios.pop(antiguo)
                ejercicios[nuevo] = Ejercicio(nuevo, e.material, e.musculo, (antiguo, *e.alias))
    if not ejercicios:
        raise ValueError(f"No se ha encontrado ningún ejercicio en {ruta}")
    return Catalogo(list(ejercicios.values()))
