"""Detección de cabeceras de fecha en las notas.

Se reconocen al principio de la línea, opcionalmente tras el día de la semana:

    12/03/2023    12-03-23    12.3.2023    12/3          2023-03-12
    Lunes 12/3    lunes, 12 de marzo    12 marzo 2023    12 mar 23
    --- 12/03/2023 Pecho y tríceps ---  (lo que sigue a la fecha es la etiqueta)

Para no confundir una fecha con series ("dominadas 10/8/7", "60-8"):
  * la fecha tiene que ir al principio de la línea;
  * con guion ("12-3") sólo se acepta si lleva año, porque "12-3" también
    es "12 kg x 3 reps";
  * si lo que sigue a la fecha contiene series, no es una cabecera.
"""

from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass
from datetime import date

from . import notation

MESES = {
    "enero": 1, "ene": 1, "febrero": 2, "feb": 2, "marzo": 3, "mar": 3,
    "abril": 4, "abr": 4, "mayo": 5, "may": 5, "junio": 6, "jun": 6,
    "julio": 7, "jul": 7, "agosto": 8, "ago": 8, "septiembre": 9, "setiembre": 9,
    "sept": 9, "sep": 9, "set": 9, "octubre": 10, "oct": 10, "noviembre": 11,
    "nov": 11, "diciembre": 12, "dic": 12,
}
_DIAS = r"(?:lunes|martes|miercoles|jueves|viernes|sabado|domingo|lun|mar|mie|jue|vie|sab|dom)\.?"
_MES = "|".join(sorted(MESES, key=len, reverse=True))
_FIN = r"(?=$|[\s:,)\]\-–—.])"

_ISO = re.compile(rf"^(?P<y>\d{{4}})[-/.](?P<m>\d{{1,2}})[-/.](?P<d>\d{{1,2}}){_FIN}")
_NUMERICA = re.compile(
    rf"^(?P<d>\d{{1,2}})(?P<sep>[/.\-])(?P<m>\d{{1,2}})(?:(?P=sep)(?P<y>\d{{4}}|\d{{2}}))?{_FIN}")
_TEXTO = re.compile(
    rf"^(?P<d>\d{{1,2}})\s*(?:de\s+)?(?P<mes>{_MES})\.?(?:,?\s*(?:de(?:l)?\s+)?(?P<y>\d{{4}}|\d{{2}}))?{_FIN}")
_PREFIJO = re.compile(rf"^[^\w]*(?:{_DIAS}[\s,]*)?")
_SOBRANTE = re.compile(r"^[\s:,.\-–—)\]]+|[\s:,.\-–—(\[*=#]+$")


@dataclass(frozen=True)
class Cabecera:
    dia: int
    mes: int
    anio: int | None
    etiqueta: str | None


def sin_tildes(texto: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFKD", texto) if not unicodedata.combining(c))


def detectar(linea: str) -> Cabecera | None:
    """Devuelve la fecha (y la etiqueta que la acompaña) si la línea es una cabecera."""
    original = linea.strip()
    texto = sin_tildes(original).lower()
    prefijo = _PREFIJO.match(texto)
    inicio = prefijo.end() if prefijo else 0
    resto_texto = texto[inicio:]

    for patron in (_ISO, _NUMERICA, _TEXTO):
        m = patron.match(resto_texto)
        if not m:
            continue
        grupos = m.groupdict()
        mes = MESES[grupos["mes"]] if grupos.get("mes") else int(grupos["m"])
        dia = int(grupos["d"])
        anio = _anio(grupos.get("y"))
        if patron is _NUMERICA and grupos["sep"] == "-" and anio is None:
            return None
        if not _valida(dia, mes, anio):
            return None
        # El texto original (con tildes y mayúsculas) tiene la misma longitud
        # salvo caracteres compuestos; se corta por la parte normalizada.
        resto = _SOBRANTE.sub("", _cortar(original, inicio + m.end()))
        if resto and notation.parse(resto).sets:
            return None
        return Cabecera(dia, mes, anio, resto or None)
    return None


def resolver(cab: Cabecera, anio_actual: int | None, mes_anterior: int | None) -> tuple[date, bool]:
    """Completa el año si falta. Devuelve la fecha y si el año se ha deducido.

    Si las notas van en orden y se pasa de diciembre a enero (o al revés en
    notas con lo más nuevo arriba) sin año explícito, se cambia de año.
    """
    if cab.anio is not None:
        return date(cab.anio, cab.mes, cab.dia), False
    if anio_actual is None:
        raise ValueError("fecha sin año y no hay ningún año anterior; usa --anio")
    anio = anio_actual
    if mes_anterior is not None:
        if mes_anterior >= 10 and cab.mes <= 3:
            anio += 1
        elif mes_anterior <= 3 and cab.mes >= 10:
            anio -= 1
    return date(anio, cab.mes, cab.dia), True


def _anio(texto: str | None) -> int | None:
    if texto is None:
        return None
    valor = int(texto)
    return valor + 2000 if valor < 100 else valor


def _valida(dia: int, mes: int, anio: int | None) -> bool:
    try:
        date(anio or 2000, mes, dia)  # 2000 es bisiesto: acepta el 29/2 sin año
        return anio is None or 2000 <= anio <= 2100
    except ValueError:
        return False


def _cortar(original: str, posicion_normalizada: int) -> str:
    """Corta el texto original en la posición equivalente a la del texto sin tildes."""
    contador = 0
    for i, c in enumerate(original):
        if contador >= posicion_normalizada:
            return original[i:]
        contador += len(sin_tildes(c).lower())
    return ""
