"""Guarda y lee ``sesiones.json``: el resultado de analizar las notas, para
que la carga no tenga que volver a leerlas."""

from __future__ import annotations

import json
from datetime import date
from decimal import Decimal
from pathlib import Path

from .notation import ParsedSet
from .notes import EjercicioLeido, Sesion


def _num(d: Decimal | None) -> str | None:
    return None if d is None else format(d.normalize(), "f")


def a_dict(s: Sesion) -> dict:
    return {
        "fecha": s.fecha.isoformat(),
        "etiqueta": s.etiqueta,
        "origen": s.origen,
        "anio_deducido": s.anio_deducido,
        "rutina": s.rutina,
        "notas": s.notas,
        "ejercicios": [{
            "texto": e.texto, "raw": e.raw, "origen": e.origen,
            "calentamientos": e.calentamientos, "incompletas": e.incompletas, "comentarios": e.comentarios,
            "series": [{"peso_kg": _num(p.weight_kg), "reps": p.reps, "rir": _num(p.rir),
                        "tipo": p.type, "raw": p.raw} for p in e.series],
        } for e in s.ejercicios],
    }


def de_dict(d: dict) -> Sesion:
    return Sesion(
        fecha=date.fromisoformat(d["fecha"]), etiqueta=d.get("etiqueta"), origen=d.get("origen", ""),
        anio_deducido=d.get("anio_deducido", False), rutina=d.get("rutina"), notas=d.get("notas", []),
        ejercicios=[EjercicioLeido(e["texto"], e["raw"], e.get("origen", ""), [
            ParsedSet(Decimal(p["peso_kg"]), int(p["reps"]),
                      None if p.get("rir") is None else Decimal(p["rir"]), p["tipo"], p.get("raw", ""))
            for p in e["series"]], e.get("calentamientos", 0), e.get("incompletas", 0), e.get("comentarios", []))
            for e in d["ejercicios"]])


def guardar(sesiones: list[Sesion], ruta: Path) -> None:
    Path(ruta).write_text(json.dumps([a_dict(s) for s in sesiones], ensure_ascii=False, indent=1),
                          encoding="utf-8")


def leer(ruta: Path) -> list[Sesion]:
    return [de_dict(d) for d in json.loads(Path(ruta).read_text(encoding="utf-8"))]
