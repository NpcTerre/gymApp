"""Lectura de las notas: texto libre -> sesiones con ejercicios y series.

Reglas:
  * ``# Empujes`` (título de la nota) es la rutina: etiqueta de sus sesiones.
  * Una cabecera de fecha abre una sesión ("23 septiembre", "12/3 Pecho",
    "Pierna anterior 8 diciembre"). Si en la misma línea hay un ejercicio
    ("19 noviembre abd 45/70/95-7"), se lee también.
  * Una línea con nombre y series es un ejercicio (ver ``dialecto.py``).
  * Una línea sólo con series continúa el ejercicio anterior, o completa el
    nombre que había en la línea de arriba:
        Press militar
        30-8/32,5-6
  * Una línea sólo con texto antes del primer ejercicio es la etiqueta o una
    nota de la sesión ("Calentamiento"). Después, se avisa.
  * Un bloque separado por una línea en blanco que no empieza con fecha no
    se mezcla con la sesión anterior: se avisa y no se importa.
  * Si un fichero no tiene cabeceras, se usa la fecha de su nombre
    ("2023-03-12 pierna.txt").
Nada se descarta en silencio: todo lo que no se entiende va a ``avisos``.
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from datetime import date
from pathlib import Path

from . import dates, dialecto
from .notation import ParsedSet

_BASURA_MD = re.compile(r"^(?:\|.*\||!\[.*\]\(.*\)|[-=*_]{3,})$")
_TITULO = re.compile(r"^#{1,6}\s+(.+?)\s*#*$")
_SOLO_CALENTAMIENTO = re.compile(r"^calen\w*\.?$", re.I)
EXTENSIONES = ("*.txt", "*.md")


@dataclass
class Aviso:
    origen: str  # "notas.txt:12"
    texto: str
    motivo: str


@dataclass
class EjercicioLeido:
    texto: str                      # nombre tal y como se escribió (en minúsculas)
    raw: str                        # línea(s) original(es)
    origen: str
    series: list[ParsedSet] = field(default_factory=list)
    calentamientos: int = 0         # pesos sueltos antes de la primera serie (sin reps: no se importan)
    incompletas: int = 0            # "60-": series sin repeticiones apuntadas
    comentarios: list[str] = field(default_factory=list)


@dataclass
class Sesion:
    fecha: date
    etiqueta: str | None = None
    origen: str = ""
    anio_deducido: bool = False
    ejercicios: list[EjercicioLeido] = field(default_factory=list)
    rutina: str | None = None
    notas: list[str] = field(default_factory=list)


@dataclass
class Lectura:
    sesiones: list[Sesion]
    avisos: list[Aviso]
    lineas: int


def leer_rutas(rutas: list[Path], anio: int | None = None) -> Lectura:
    """Lee ficheros .txt/.md o carpetas con ellos (en orden alfabético)."""
    ficheros: list[Path] = []
    for ruta in rutas:
        ruta = Path(ruta)
        if ruta.is_dir():
            ficheros.extend(sorted(f for ext in EXTENSIONES for f in ruta.rglob(ext)))
        else:
            ficheros.append(ruta)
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
        self.sesiones: dict[tuple[date, str | None], Sesion] = {}
        self.avisos: list[Aviso] = []
        self.lineas = 0

    def resultado(self) -> Lectura:
        sesiones = sorted(self.sesiones.values(), key=lambda s: (s.fecha, s.rutina or ""))
        for s in sesiones:
            if not s.ejercicios:
                self.avisos.append(Aviso(s.origen, s.fecha.isoformat(), "Sesión sin ejercicios: no se importa"))
        return Lectura([s for s in sesiones if s.ejercicios], self.avisos, self.lineas)

    def leer(self, texto: str, nombre: str) -> None:
        anio = self.anio_por_defecto
        mes_anterior: int | None = None
        rutina: str | None = None
        sesion: Sesion | None = None
        pendiente: tuple[str, str] | None = None  # (texto, origen) de una línea sólo con nombre
        bloque_nuevo = False

        cab = dates.detectar(Path(nombre).stem)
        if cab is not None and cab.anio is not None:
            sesion = self._sesion(date(cab.anio, cab.mes, cab.dia), None, cab.etiqueta, f"{nombre} (nombre)", False)
            anio, mes_anterior = cab.anio, cab.mes

        def soltar_pendiente() -> None:
            nonlocal pendiente
            if pendiente is None:
                return
            texto_p, origen_p = pendiente
            pendiente = None
            if sesion is not None and not sesion.ejercicios:
                self._nota_sesion(sesion, texto_p)
            else:
                motivo = "Línea sin series: no se importa" if sesion is not None else "Sin fecha: no se importa"
                self.avisos.append(Aviso(origen_p, texto_p, motivo))

        for numero, linea in enumerate(texto.splitlines(), start=1):
            linea = linea.strip()
            if not linea:
                bloque_nuevo = True
                continue
            if _BASURA_MD.match(linea):
                continue
            self.lineas += 1
            origen = f"{nombre}:{numero}"

            if m := _TITULO.match(linea):
                rutina = m.group(1)
                continue

            cab = dates.detectar(linea)
            if cab is not None:
                soltar_pendiente()
                bloque_nuevo = False
                try:
                    fecha, deducido = dates.resolver(cab, anio, mes_anterior)
                except ValueError as e:
                    self.avisos.append(Aviso(origen, linea, str(e)))
                    sesion = None
                    continue
                anio, mes_anterior = fecha.year, fecha.month
                sesion = self._sesion(fecha, rutina, None, origen, deducido)
                for texto_extra in filter(None, (cab.prefijo, cab.etiqueta)):
                    extra = dialecto.interpretar(texto_extra)
                    if extra.tiene_series:
                        self._ejercicios(sesion, extra, origen)
                    else:
                        self._nota_sesion(sesion, texto_extra)
                continue

            if bloque_nuevo:
                bloque_nuevo = False
                if sesion is not None and sesion.ejercicios:
                    soltar_pendiente()
                    sesion = None  # un bloque nuevo sin fecha no es parte de la sesión anterior

            if _SOLO_CALENTAMIENTO.match(linea) and sesion is not None:
                sesion.notas.append(linea)
                continue

            leida = dialecto.interpretar(linea)
            if not leida.tiene_series:
                for aviso in leida.avisos:
                    self.avisos.append(Aviso(origen, linea, aviso))
                if leida.nombre:
                    soltar_pendiente()
                    pendiente = (linea, origen)
                elif leida.comentarios and sesion is not None:
                    destino = sesion.ejercicios[-1].comentarios if sesion.ejercicios else sesion.notas
                    destino.extend(leida.comentarios)
                elif not leida.avisos:
                    self.avisos.append(Aviso(origen, linea, "No se entiende la línea"))
                continue

            if sesion is None:
                soltar_pendiente()
                self.avisos.append(Aviso(origen, linea, "Sin fecha: no se importa"))
                continue

            if not leida.nombre and pendiente is not None:
                texto_p, origen_p = pendiente
                pendiente = None
                leida = dialecto.interpretar(f"{texto_p} {linea}")
                origen = origen_p

            soltar_pendiente()
            self._ejercicios(sesion, leida, origen)
        soltar_pendiente()

    def _ejercicios(self, sesion: Sesion, leida: dialecto.LineaNotas, origen: str) -> None:
        for aviso in leida.avisos:
            self.avisos.append(Aviso(origen, leida.raw, aviso))
        for e in leida.ejercicios:
            if e.nombre:
                sesion.ejercicios.append(EjercicioLeido(e.nombre, leida.raw, origen, list(e.series),
                                                        len(e.calentamientos), e.incompletas, list(e.comentarios)))
            elif sesion.ejercicios:  # sólo series: más series del ejercicio anterior
                anterior = sesion.ejercicios[-1]
                anterior.series.extend(e.series)
                anterior.incompletas += e.incompletas
                anterior.comentarios.extend(e.comentarios)
                anterior.raw += f" / {leida.raw}"
            else:
                self.avisos.append(Aviso(origen, leida.raw, "Series sin ejercicio: no se importan"))

    @staticmethod
    def _nota_sesion(sesion: Sesion, texto: str) -> None:
        """Texto sin series antes del primer ejercicio: etiqueta si aún no hay, si no nota."""
        _, comentarios = dialecto.limpiar(texto)
        base = re.sub(r"\([^)]*\)?", " ", texto)
        base = re.sub(r"\s+", " ", base).strip(" )-:,.")
        if base and sesion.etiqueta is None:
            sesion.etiqueta = base
        elif base:
            sesion.notas.append(base)
        sesion.notas.extend(comentarios)

    def _sesion(self, fecha: date, rutina: str | None, etiqueta: str | None, origen: str, deducido: bool) -> Sesion:
        clave = (fecha, rutina)
        sesion = self.sesiones.get(clave)
        if sesion is None:
            sesion = self.sesiones[clave] = Sesion(fecha, rutina or etiqueta, origen, deducido, rutina=rutina)
        elif etiqueta and not sesion.etiqueta:
            sesion.etiqueta = etiqueta
        return sesion
