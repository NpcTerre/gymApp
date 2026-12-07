"""Lectura de las notas: texto libre -> sesiones con ejercicios y series.

Reglas:
  * Una cabecera de fecha abre una sesión (o continúa la de ese día si ya
    existía). Lo que acompaña a la fecha es la etiqueta: "12/3 Pecho".
  * Una línea con nombre y series es un ejercicio: "Press plano 40-10/50-8".
  * Una línea sólo con series continúa el ejercicio anterior, o completa
    el nombre que había en la línea de arriba:
        Press plano libre
        40-10/50-8/45-8
  * Una línea sólo con texto justo después de la fecha es la etiqueta
    ("Pecho y tríceps"). En otro sitio, se avisa.
  * Si un fichero no tiene cabeceras, se usa la fecha de su nombre
    ("2023-03-12 pierna.txt").
Nada se descarta en silencio: todo lo que no se entiende va a ``avisos``.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from datetime import date
from pathlib import Path

from . import dates, notation


@dataclass
class Aviso:
    origen: str  # "notas.txt:12"
    texto: str
    motivo: str


@dataclass
class EjercicioLeido:
    texto: str                      # nombre tal y como se escribió (normalizado por el parser)
    raw: str                        # línea(s) original(es)
    origen: str
    series: list[notation.ParsedSet] = field(default_factory=list)


@dataclass
class Sesion:
    fecha: date
    etiqueta: str | None = None
    origen: str = ""
    anio_deducido: bool = False
    ejercicios: list[EjercicioLeido] = field(default_factory=list)


@dataclass
class Lectura:
    sesiones: list[Sesion]
    avisos: list[Aviso]
    lineas: int


def leer_rutas(rutas: list[Path], anio: int | None = None) -> Lectura:
    """Lee ficheros .txt o carpetas con .txt (en orden alfabético)."""
    ficheros: list[Path] = []
    for ruta in rutas:
        ruta = Path(ruta)
        ficheros.extend(sorted(ruta.rglob("*.txt")) if ruta.is_dir() else [ruta])
    lector = _Lector(anio)
    for f in ficheros:
        lector.leer(f.read_text(encoding="utf-8-sig", errors="replace"), f.name)
    return lector.resultado()


def leer_texto(texto: str, nombre: str = "notas.txt", anio: int | None = None) -> Lectura:
    lector = _Lector(anio)
    lector.leer(texto, nombre)
    return lector.resultado()


class _Lector:
    def __init__(self, anio: int | None):
        self.anio_por_defecto = anio
        self.sesiones: dict[date, Sesion] = {}
        self.avisos: list[Aviso] = []
        self.lineas = 0

    def resultado(self) -> Lectura:
        sesiones = [s for s in sorted(self.sesiones.values(), key=lambda s: s.fecha)]
        for s in sesiones:
            if not s.ejercicios:
                self.avisos.append(Aviso(s.origen, s.fecha.isoformat(), "Sesión sin ejercicios: no se importa"))
        return Lectura([s for s in sesiones if s.ejercicios], self.avisos, self.lineas)

    def leer(self, texto: str, nombre: str) -> None:
        anio = self.anio_por_defecto
        mes_anterior: int | None = None
        sesion: Sesion | None = None
        pendiente: tuple[str, str] | None = None  # (texto, origen) de una línea sólo con nombre

        cab = dates.detectar(Path(nombre).stem)
        if cab is not None and cab.anio is not None:
            sesion = self._sesion(date(cab.anio, cab.mes, cab.dia), cab.etiqueta, f"{nombre} (nombre)", False)
            anio, mes_anterior = cab.anio, cab.mes

        def soltar_pendiente() -> None:
            nonlocal pendiente
            if pendiente is None:
                return
            texto_p, origen_p = pendiente
            pendiente = None
            if sesion is not None and not sesion.ejercicios and sesion.etiqueta is None:
                sesion.etiqueta = texto_p
            else:
                self.avisos.append(Aviso(origen_p, texto_p, "Línea sin series: no se importa"))

        for numero, linea in enumerate(texto.splitlines(), start=1):
            linea = linea.strip()
            if not linea:
                continue
            self.lineas += 1
            origen = f"{nombre}:{numero}"

            cab = dates.detectar(linea)
            if cab is not None:
                soltar_pendiente()
                try:
                    fecha, deducido = dates.resolver(cab, anio, mes_anterior)
                except ValueError as e:
                    self.avisos.append(Aviso(origen, linea, str(e)))
                    sesion = None
                    continue
                anio, mes_anterior = fecha.year, fecha.month
                sesion = self._sesion(fecha, cab.etiqueta, origen, deducido)
                continue

            parsed = notation.parse(linea)
            if not parsed.sets:
                if parsed.exercise_text:
                    soltar_pendiente()
                    pendiente = (linea, origen)
                else:
                    self.avisos.append(Aviso(origen, linea, "No se entiende la línea"))
                continue

            if sesion is None:
                pendiente = None
                self.avisos.append(Aviso(origen, linea, "Ejercicio antes de cualquier fecha: no se importa"))
                continue

            if not parsed.exercise_text and pendiente is not None:
                texto_p, origen_p = pendiente
                pendiente = None
                parsed = notation.parse(f"{texto_p} {linea}")
                origen = origen_p

            soltar_pendiente()
            for w in parsed.warnings:
                if w != "Falta el nombre del ejercicio":  # se trata justo debajo
                    self.avisos.append(Aviso(origen, parsed.raw, w))

            if parsed.exercise_text:
                sesion.ejercicios.append(EjercicioLeido(parsed.exercise_text, parsed.raw, origen, list(parsed.sets)))
            elif sesion.ejercicios:
                anterior = sesion.ejercicios[-1]
                anterior.series.extend(parsed.sets)
                anterior.raw += f" / {parsed.raw}"
            else:
                self.avisos.append(Aviso(origen, linea, "Series sin ejercicio: no se importan"))
        soltar_pendiente()

    def _sesion(self, fecha: date, etiqueta: str | None, origen: str, deducido: bool) -> Sesion:
        sesion = self.sesiones.get(fecha)
        if sesion is None:
            sesion = self.sesiones[fecha] = Sesion(fecha, etiqueta, origen, deducido)
        elif etiqueta and not sesion.etiqueta:
            sesion.etiqueta = etiqueta
        return sesion
