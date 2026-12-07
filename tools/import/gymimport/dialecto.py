"""Notación de las notas antiguas, más libre que la de la app.

La app entiende ``Press Plano Libre 40-10/50-8/45-8`` (ver ``notation.py``).
Las notas reales, escritas deprisa entre series, añaden cosas que la app no
necesita, así que esta capa las traduce antes de usar la misma gramática:

    Multi 0/10/20/40-8/40-6          números sueltos antes de la primera serie = calentamiento (kg)
    Aperturas 55-8’5/50-7-4p         ’ ' o , como decimal; "-4p" = 4 parciales
    Laterales 40-12/40-9d25-8d       "d" = drop set: 40x9 y sin descanso 25x8
    Femoral 60-8-45-7-30-7           cadena sin "d" = también drop set
    Multi 40-5-3a/35-8-2ay           "-3a", "-2ay", "-4ayuda" = repeticiones con ayuda
    Militar 20-10(me dolía el codo)  comentarios entre paréntesis -> notas
    Por encima 50-12/50-10/50-       "50-" = serie sin repeticiones apuntadas (no se importa)
    Katana20-10/20-8                 nombre y series pegados
    Tríceps V Bi serie laterales 65-10 10-12/65-8 10-10   superserie: dos ejercicios
    Jalón 80-9’5                      media repetición: cuenta 9

Las repeticiones parciales, las ayudas y las medias repeticiones no cambian
el número de repeticiones completas: se conservan en ``raw_input``.
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from decimal import Decimal, ROUND_FLOOR

from . import notation
from .notation import CALENTAMIENTO, EFECTIVA, ParsedSet

DROPSET = "dropset"
_NUM = r"\d+(?:\.\d+)?"
_SERIE = re.compile(rf"(?P<w>\+?{_NUM})(?:kg)?-(?P<r>{_NUM})")
_CADENA = re.compile(rf"-(?P<w>{_NUM})-(?P<r>\d+)")
_EXTRA = re.compile(r"-(?P<n>\d+)(?P<k>ayuda|atuda|ay|a|p|h|d)?(?![\d.])")
_DROP = re.compile(rf"d(?P<w>{_NUM})-(?P<r>{_NUM})")
_MARCA = re.compile(r"dp?(?![\d])|p(?![\d])")
_ESFUERZO = re.compile(rf"(?:rir|r)(?P<rir>{_NUM})|rpe(?P<rpe>{_NUM})")
_INCOMPLETA = re.compile(rf"^\+?{_NUM}-$")
_SOLO_NUMERO = re.compile(rf"^{_NUM}$")
_SUPERSERIE = re.compile(r"^(?P<a>.+?)\s+bi(?:\s+serie)?\s+(?P<b>.+)$")
_CALENTAMIENTO_NOMBRE = re.compile(r"\b(?:calentamiento|calentar|calen)\b")
MAX_CALENTAMIENTO = Decimal(1000)


@dataclass
class EjercicioLinea:
    nombre: str
    series: list[ParsedSet] = field(default_factory=list)
    calentamientos: list[Decimal] = field(default_factory=list)
    incompletas: int = 0
    comentarios: list[str] = field(default_factory=list)


@dataclass
class LineaNotas:
    raw: str
    ejercicios: list[EjercicioLinea]
    comentarios: list[str]
    avisos: list[str]

    @property
    def nombre(self) -> str:
        return self.ejercicios[0].nombre if self.ejercicios else ""

    @property
    def tiene_series(self) -> bool:
        return any(e.series or e.calentamientos or e.incompletas for e in self.ejercicios)


def limpiar(texto: str) -> tuple[str, list[str]]:
    """Quita comentarios entre paréntesis y unifica decimales y guiones."""
    comentarios = [c.strip() for c in re.findall(r"\(([^()]*)\)", texto) if c.strip()]
    s = re.sub(r"\([^()]*\)", " ", texto)
    if (m := re.search(r"\(([^/]*)", s)) is not None:  # paréntesis sin cerrar: hasta la siguiente "/"
        if m.group(1).strip():
            comentarios.append(m.group(1).strip())
        s = s[:m.start()] + " " + s[m.end():]
    s = s.replace(")", " ").lower()
    s = re.sub(r"(\d)\s*[’'´`,](\d)", r"\1.\2", s)          # 27’5 -> 27.5
    s = re.sub(r"(\d)\s*[–—~]\s*", r"\1-", s)               # 60–11, 100~10 -> 60-11
    s = re.sub(r"(\d)l(\d)", r"\1/\2", s)                   # 65-10l65-9: "l" por "/"
    s = re.sub(r"([a-záéíóúüñ]{3,})(\d+(?:\.\d+)?-\d)", r"\1 \2", s)  # katana25-6
    s = re.sub(r"(\d)\s*kg\b", r"\1kg", s)
    s = re.sub(r"\b(rir|rpe|r)\s+(\d)", r"\1\2", s)
    return s, comentarios


def interpretar(linea: str) -> LineaNotas:
    raw = linea.strip()
    s, comentarios = limpiar(raw)
    tokens = re.sub(r"[/;|]", " / ", s).replace(",", " ").split()

    i = 0
    while i < len(tokens) and not _es_numerico(tokens[i]):
        i += 1
    nombre = " ".join(t for t in tokens[:i] if t != "/")
    nombre = re.sub(r"^[\s\-:]+|[\s\-:.]+$", "", _CALENTAMIENTO_NOMBRE.sub(" ", nombre))
    nombre = re.sub(r"\s+", " ", nombre).strip()

    grupos: list[list[str]] = [[]]
    palabras: list[str] = []
    for t in tokens[i:]:
        if t == "/":
            grupos.append([])
        elif _es_numerico(t):
            grupos[-1].append(t)
        else:
            palabras.append(t)
    grupos = [g for g in grupos if g]
    if palabras:
        comentarios.append(" ".join(palabras))

    avisos: list[str] = []
    if (m := _SUPERSERIE.match(nombre)) and grupos and all(len(g) == 2 for g in grupos):
        a, b = EjercicioLinea(m["a"]), EjercicioLinea(m["b"])
        for g in grupos:
            _leer_tokens([g[0]], a, avisos)
            _leer_tokens([g[1]], b, avisos)
        ejercicios = [a, b]
    elif re.match(r"^bi\s+serie\b", nombre):
        return LineaNotas(raw, [], comentarios, ["Superserie sin el nombre del primer ejercicio: no se importa"])
    else:
        e = EjercicioLinea(nombre)
        _leer_tokens([t for g in grupos for t in g], e, avisos)
        _solo_repeticiones(e)
        ejercicios = [e] if (nombre or e.series or e.calentamientos or e.incompletas) else []
    for e in ejercicios:
        e.comentarios = list(comentarios)
    return LineaNotas(raw, ejercicios, comentarios, avisos)


def _solo_repeticiones(e: EjercicioLinea) -> None:
    """Como en la app, "Dominadas 10/8/7" (sólo números, ninguna serie con peso)
    son repeticiones con el peso corporal, no calentamientos."""
    if e.series or e.incompletas or not e.calentamientos:
        return
    if all(c == c.to_integral_value() and 1 <= c <= 100 for c in e.calentamientos):
        e.series = [ParsedSet(Decimal(0), int(c), None, EFECTIVA, format(c, "f")) for c in e.calentamientos]
        e.calentamientos = []


def _es_numerico(token: str) -> bool:
    return bool(re.match(r"^[cw+]?\d", token) or notation.EFFORT_ONLY.match(token))


def _leer_tokens(tokens: list[str], e: EjercicioLinea, avisos: list[str]) -> None:
    for t in tokens:
        if (m := notation.EFFORT_ONLY.match(t)) is not None:  # "r2" suelto: RIR de la serie anterior
            if not e.series:
                avisos.append(f'"{t}" sin serie a la que aplicarlo')
                continue
            ultima = e.series.pop()
            e.series.append(ParsedSet(ultima.weight_kg, ultima.reps, notation._rir(m), ultima.type, f"{ultima.raw} {t}"))
            continue
        # 1) La gramática de la app tal cual (60x8, 3x10@60, 100-5x3, c40-10, r2...)
        compartida: list[ParsedSet] = []
        if (notation.WEIGHT_REPS.match(t) or notation.SETS_REPS_AT.match(t)) and notation._parse_token(t, compartida):
            e.series.extend(compartida)
            continue
        # 2) Número suelto: calentamiento antes de la primera serie, si no serie sin reps
        if _SOLO_NUMERO.match(t):
            peso = Decimal(t)
            if e.series:
                e.incompletas += 1
            elif peso > MAX_CALENTAMIENTO:
                avisos.append(f'"{t}" no parece un peso (¿falta un guion?)')
            else:
                e.calentamientos.append(peso)
            continue
        if _INCOMPLETA.match(t):
            e.incompletas += 1
            continue
        # 3) Series de las notas: 50-12-2p, 45-8d30-7d, 65-8-50-7, 85-9.5...
        series, resto = _leer_serie(t)
        e.series.extend(series)
        if resto:
            avisos.append(f'No entiendo "{resto}" en "{t}"' if series else f'No entiendo "{t}"')


def _leer_serie(token: str) -> tuple[list[ParsedSet], str]:
    m = _SERIE.match(token)
    if not m:
        return [], token
    series = [_serie(m["w"], m["r"], EFECTIVA, m.group(0))]
    pos = m.end()
    while pos < len(token):
        for patron in (_CADENA, _DROP, _EXTRA, _ESFUERZO, _MARCA):
            m = patron.match(token, pos)
            if m:
                break
        else:
            return series, token[pos:]
        if patron in (_CADENA, _DROP):
            series.append(_serie(m["w"], m["r"], DROPSET, m.group(0).lstrip("-d")))
        elif patron is _ESFUERZO:
            ultima = series.pop()
            rir = Decimal(m["rir"]) if m["rir"] else max(Decimal(10) - Decimal(m["rpe"]), Decimal(0))
            series.append(ParsedSet(ultima.weight_kg, ultima.reps, rir, ultima.type, ultima.raw + m.group(0)))
        else:  # parciales, ayudas, marcas: sólo se anotan en el texto original
            ultima = series.pop()
            series.append(ParsedSet(ultima.weight_kg, ultima.reps, ultima.rir, ultima.type, ultima.raw + m.group(0)))
        pos = m.end()
    return [s for s in series if s.reps >= 1], ""


def _serie(peso: str, reps: str, tipo: str, raw: str) -> ParsedSet:
    completas = int(Decimal(reps).to_integral_value(rounding=ROUND_FLOOR))  # 9’5 -> 9 completas
    return ParsedSet(Decimal(peso.lstrip("+")), min(completas, 100), None, tipo, raw)
