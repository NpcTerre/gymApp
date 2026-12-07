"""Port a Python de ``NotationParser.java`` (backend/.../quicklog).

Es la misma gramática, regla a regla, para que una línea del bloc de notas se
interprete igual al importarla que al escribirla en la app:

    Press Plano Libre 40-10/50-8/45-8     peso-reps, separadas por / ; | o espacios
    press banca 60x8 r2 / 62,5x6 rir1     "x" también vale; RIR con r2 o rir2; coma decimal
    sentadilla c40-10 80-5x3              c (o w) = calentamiento; "x3" al final = 3 series iguales
    remo barra 3x10@60                    series x reps @ peso
    dominadas 10/8/7                      sólo reps = peso corporal
    dominadas +10-6/+10-5                 lastre
    curl z 30-10 rpe8                     RPE 8 = RIR 2

``tests/test_notation.py`` repite los casos de ``NotationParserTest.java``: si
se cambia la gramática en un lado, los tests del otro lado lo detectan.
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from decimal import Decimal

CALENTAMIENTO = "calentamiento"
EFECTIVA = "efectiva"

_NUM = r"\d+(?:\.\d+)?"
_EFFORT = rf"(?:(?:rir|r)(?P<rir>{_NUM})|rpe(?P<rpe>{_NUM}))?"

# Java compila sin UNICODE_CHARACTER_CLASS: \d, \s y \b son ASCII. re.ASCII hace lo mismo.
_A = re.ASCII
WEIGHT_REPS = re.compile(
    rf"^(?P<warm>[cw])?\+?(?P<w>{_NUM})(?:kg)?[-x](?P<r>\d+)(?:x(?P<n>\d+))?{_EFFORT}$", _A)
SETS_REPS_AT = re.compile(
    rf"^(?P<warm>[cw])?(?P<n>\d+)x(?P<r>\d+)@(?P<w>{_NUM})(?:kg)?{_EFFORT}$", _A)
BARE_REPS = re.compile(rf"^(?P<warm>[cw])?(?P<r>\d+){_EFFORT}$", _A)
EFFORT_ONLY = re.compile(rf"^(?:(?:rir|r)(?P<rir>{_NUM})|rpe(?P<rpe>{_NUM}))$", _A)

MAX_REPEAT = 20


@dataclass(frozen=True)
class ParsedSet:
    weight_kg: Decimal
    reps: int
    rir: Decimal | None
    type: str
    raw: str


@dataclass(frozen=True)
class ParsedLine:
    raw: str
    exercise_text: str
    sets: tuple[ParsedSet, ...] = field(default_factory=tuple)
    warnings: tuple[str, ...] = field(default_factory=tuple)


def normalize(raw: str) -> str:
    """Igual que ``NotationParser.normalize``: minúsculas, "60 x 8" -> "60x8",
    "rir 2" -> "rir2", coma decimal -> punto y separadores -> espacios."""
    s = raw.lower().replace("×", "x").replace("*", "x")
    s = re.sub(r"(\d),(\d)", r"\1.\2", s, flags=_A)
    s = re.sub(r"[/;|,]", " ", s)
    s = re.sub(r"(\d)\s*kg\b", r"\1kg", s, flags=_A)
    # Java usa (?<=\d|kg); Python no admite lookbehind de ancho variable.
    s = re.sub(r"(?:(?<=\d)|(?<=kg))\s*([x@-])\s*", r"\1", s, flags=_A)
    s = re.sub(r"\b(rir|rpe|r)\s+(\d)", r"\1\2", s, flags=_A)
    s = s.replace(":", " ")
    return re.sub(r"\s+", " ", s, flags=_A).strip()


def parse(line: str | None) -> ParsedLine:
    raw = (line or "").strip()
    normalized = normalize(raw)
    tokens = normalized.split(" ") if normalized else []

    first = _first_set_token(tokens)
    exercise_text = _clean_name(" ".join(tokens[:first]))

    sets: list[ParsedSet] = []
    warnings: list[str] = []
    for token in tokens[first:]:
        if not _parse_token(token, sets):
            warnings.append(f'No entiendo "{token}"')
    if not exercise_text:
        warnings.append("Falta el nombre del ejercicio")
    if not sets:
        warnings.append("No hay ninguna serie")
    return ParsedLine(raw, exercise_text, tuple(sets), tuple(warnings))


def is_set(token: str) -> bool:
    return bool(WEIGHT_REPS.match(token) or SETS_REPS_AT.match(token) or BARE_REPS.match(token))


def _first_set_token(tokens: list[str]) -> int:
    """Índice del primer token que es una serie. Si la línea empieza por
    números sueltos seguidos de series con peso ("prensa 45 100-10"), esos
    números forman parte del nombre."""
    first = next((i for i, t in enumerate(tokens) if is_set(t)), len(tokens))
    i = first
    while i < len(tokens) and BARE_REPS.match(tokens[i]):
        i += 1
    weighted_after_bare = (first < i < len(tokens)
                           and bool(WEIGHT_REPS.match(tokens[i]) or SETS_REPS_AT.match(tokens[i])))
    return i if weighted_after_bare and first > 0 else first


def _clean_name(name: str) -> str:
    return re.sub(r"^[\s\-]+|[\s\-]+$", "", name)


def _parse_token(token: str, sets: list[ParsedSet]) -> bool:
    if m := EFFORT_ONLY.match(token):
        if not sets:
            return False
        last = sets.pop()
        sets.append(ParsedSet(last.weight_kg, last.reps, _rir(m), last.type, f"{last.raw} {token}"))
        return True
    if m := SETS_REPS_AT.match(token):
        return _add_sets(sets, m, Decimal(m["w"]), int(m["n"]), token)
    if m := WEIGHT_REPS.match(token):
        return _add_sets(sets, m, Decimal(m["w"]), int(m["n"]) if m["n"] else 1, token)
    if m := BARE_REPS.match(token):
        return _add_sets(sets, m, Decimal(0), 1, token)
    return False


def _add_sets(sets: list[ParsedSet], m: re.Match, weight: Decimal, times: int, token: str) -> bool:
    reps = int(m["r"])
    if not (1 <= reps <= 100) or not (1 <= times <= MAX_REPEAT):
        return False
    kind = CALENTAMIENTO if m["warm"] else EFECTIVA
    sets.extend(ParsedSet(weight, reps, _rir(m), kind, token) for _ in range(times))
    return True


def _rir(m: re.Match) -> Decimal | None:
    if m["rir"] is not None:
        return Decimal(m["rir"])
    if m["rpe"] is not None:
        return max(Decimal(10) - Decimal(m["rpe"]), Decimal(0))
    return None
