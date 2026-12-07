"""Carga en el backend: sesiones -> ``PUT /api/sessions/{id}``.

Los ids se derivan de la fecha con UUID v5, así que importar dos veces las
mismas notas no duplica nada: el ``PUT`` sustituye la sesión de ese día.
Antes se guardan como alias aprendidos los nombres que se han asignado a
mano, para que la app los reconozca también al escribir a diario.
"""

from __future__ import annotations

import json
import urllib.error
import urllib.parse
import urllib.request
import uuid
from dataclasses import dataclass, field
from datetime import date, datetime, time, timezone
from decimal import Decimal
from typing import Protocol

from .catalog import Catalogo, Ejercicio, normalizar
from .mapping import Decision, Fila, Ignorado, clave
from .notes import Sesion

ESPACIO_IDS = uuid.UUID("6a1d0c2e-3f4b-5a6c-8d7e-9f0a1b2c3d4e")
MAX_EJERCICIOS, MAX_SERIES, MAX_PESO, MAX_RIR = 40, 30, Decimal(1000), Decimal(10)


class Api(Protocol):
    def id_ejercicio(self, nombre: str) -> int | None: ...
    def aprender_alias(self, ejercicio_id: int, alias: str) -> None: ...
    def guardar_sesion(self, sesion: dict) -> None: ...


COOKIE_SESION = "gymapp_session"


class ErrorLogin(RuntimeError):
    pass


class ApiHttp:
    """Cliente mínimo con la biblioteca estándar (sin dependencias).

    La API exige sesión: ``entrar()`` hace el mismo login que la PWA y guarda
    el token que el servidor pone en la cookie. Después se manda en la
    cabecera ``Authorization: Bearer``, que el backend también acepta.
    """

    def __init__(self, base: str, timeout: float = 15):
        self.base = base.rstrip("/")
        self.timeout = timeout
        self.token: str | None = None

    def entrar(self, usuario: str, contrasena: str, timeout: float = 120) -> None:
        # timeout largo: en el plan gratuito el servidor puede estar dormido (~1 min en arrancar)
        datos = json.dumps({"username": usuario, "password": contrasena}).encode()
        req = urllib.request.Request(self.base + "/api/auth/login", data=datos, method="POST",
                                     headers={"Content-Type": "application/json", "Accept": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                cookies = r.headers.get_all("Set-Cookie") or []
        except urllib.error.HTTPError as e:
            if e.code == 401:
                raise ErrorLogin("Usuario o contraseña incorrectos") from e
            if e.code == 429:
                raise ErrorLogin(f"Demasiados intentos; espera {e.headers.get('Retry-After', '?')} s") from e
            raise ErrorLogin(f"Login -> HTTP {e.code}") from e
        for c in cookies:
            nombre, _, resto = c.partition("=")
            if nombre.strip() == COOKIE_SESION:
                self.token = resto.split(";", 1)[0]
                return
        raise ErrorLogin("El servidor no ha devuelto la sesión")

    def _peticion(self, metodo: str, ruta: str, cuerpo: dict | None = None):
        datos = None if cuerpo is None else json.dumps(cuerpo).encode()
        cabeceras = {"Content-Type": "application/json", "Accept": "application/json"}
        if self.token:
            cabeceras["Authorization"] = f"Bearer {self.token}"
        req = urllib.request.Request(self.base + ruta, data=datos, method=metodo, headers=cabeceras)
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as r:
                contenido = r.read()
        except urllib.error.HTTPError as e:
            detalle = e.read().decode(errors="replace")[:300]
            if e.code == 401:
                raise ErrorLogin(f"{metodo} {ruta} -> 401: falta iniciar sesión o ha caducado") from e
            raise RuntimeError(f"{metodo} {ruta} -> HTTP {e.code}: {detalle}") from e
        return json.loads(contenido) if contenido else None

    def id_ejercicio(self, nombre: str) -> int | None:
        q = urllib.parse.urlencode({"q": nombre, "limit": 1})
        for m in self._peticion("GET", f"/api/exercises?{q}") or []:
            if m.get("score", 0) >= 1 and normalizar(m.get("name", "")) == normalizar(nombre):
                return int(m["exerciseId"])
        return None

    def aprender_alias(self, ejercicio_id: int, alias: str) -> None:
        self._peticion("POST", f"/api/exercises/{ejercicio_id}/aliases", {"alias": alias})

    def guardar_sesion(self, sesion: dict) -> None:
        self._peticion("PUT", f"/api/sessions/{sesion['id']}", sesion)

    def listar_sesiones(self) -> list[dict]:
        # Con from/to la API devuelve todas las del rango, sin límite.
        q = urllib.parse.urlencode({"from": "2000-01-01T00:00:00Z", "to": "2100-01-01T00:00:00Z"})
        return self._peticion("GET", f"/api/sessions?{q}") or []

    def borrar_sesion(self, sesion_id: str) -> None:
        self._peticion("DELETE", f"/api/sessions/{sesion_id}")


@dataclass
class Plan:
    sesiones: list[dict] = field(default_factory=list)
    alias: list[tuple[str, str]] = field(default_factory=list)  # (alias, nombre canónico)
    pendientes: dict[str, int] = field(default_factory=dict)    # texto -> veces sin asignar
    ignorados: int = 0
    avisos: list[str] = field(default_factory=list)

    @property
    def series(self) -> int:
        return sum(len(e["sets"]) for s in self.sesiones for e in s["exercises"])


MARCA_IMPORTADA = "Importada de las notas antiguas"


def es_importada(sesion: dict) -> bool:
    """Una sesión la creó el importador si su id es un UUID v5 (la app usa v4
    aleatorios) y sus notas empiezan por la marca que pone ``planificar``.
    Las dos condiciones a la vez: nada apuntado desde la app puede cumplirlas."""
    try:
        version = uuid.UUID(str(sesion.get("id"))).version
    except ValueError:
        return False
    return version == 5 and (sesion.get("notes") or "").startswith(MARCA_IMPORTADA)


def id_sesion(fecha: date, rutina: str | None = None) -> uuid.UUID:
    """Mismo día y misma rutina -> mismo id, en cada importación."""
    clave = f"sesion:{fecha.isoformat()}" + (f":{normalizar(rutina)}" if rutina else "")
    return uuid.uuid5(ESPACIO_IDS, clave)


def planificar(sesiones: list[Sesion], filas: list[Fila], decisiones: dict[str, Decision],
               catalogo: Catalogo, ids: dict[str, int], hora: time, zona) -> Plan:
    """Construye los cuerpos de los PUT sin llamar a nada (para --simular y tests).

    ``ids`` traduce el nombre canónico del ejercicio a su id en la base de datos.
    """
    plan = Plan()
    # Un nombre asignado a mano se aprende como alias sólo si significa lo
    # mismo en todas las rutinas; si no, sería ambiguo al escribir en la app.
    por_texto: dict[str, set] = {}
    for fila in filas:
        por_texto.setdefault(normalizar(fila.texto), set()).add(decisiones.get(fila.clave))
    vistos = set()
    for fila in filas:
        norm = normalizar(fila.texto)
        destinos = por_texto[norm]
        d = next(iter(destinos))
        if (norm not in vistos and len(destinos) == 1 and isinstance(d, Ejercicio)
                and catalogo.exacto(fila.texto) != d):
            plan.alias.append((fila.texto[:80], d.nombre))
        vistos.add(norm)

    for s in sesiones:
        sid = id_sesion(s.fecha, s.rutina)
        ejercicios = []
        for e in s.ejercicios:
            d = decisiones.get(clave(s.rutina, e.texto))
            if isinstance(d, Ignorado):
                plan.ignorados += 1
                continue
            if d is None:
                plan.pendientes[e.texto] = plan.pendientes.get(e.texto, 0) + 1
                continue
            if d.nombre not in ids:
                plan.avisos.append(f"{e.origen}: el backend no tiene \"{d.nombre}\"")
                continue
            ejercicios.append((e, ids[d.nombre]))

        if not ejercicios:
            continue
        if len(ejercicios) > MAX_EJERCICIOS:
            plan.avisos.append(f"{s.fecha}: {len(ejercicios)} ejercicios, sólo se importan {MAX_EJERCICIOS}")
            ejercicios = ejercicios[:MAX_EJERCICIOS]

        inicio = datetime.combine(s.fecha, hora, tzinfo=zona).astimezone(timezone.utc)
        dto = {
            "id": str(sid),
            "label": (s.etiqueta or "Importada")[:60],
            "startedAt": inicio.isoformat().replace("+00:00", "Z"),
            "endedAt": None,
            "sessionRpe": None,
            "notes": " · ".join([f"{MARCA_IMPORTADA} ({s.origen})", *s.notas])[:2000],
            "exercises": [],
        }
        for pos, (e, ejercicio_id) in enumerate(ejercicios):
            series = []
            for p in e.series:
                if p.weight_kg > MAX_PESO:
                    plan.avisos.append(f"{e.origen}: \"{p.raw}\" pesa más de {MAX_PESO} kg, se omite")
                    continue
                rir = p.rir
                if rir is not None and rir > MAX_RIR:
                    plan.avisos.append(f"{e.origen}: RIR {rir} fuera de rango en \"{p.raw}\", se deja vacío")
                    rir = None
                series.append((p, rir))
            if len(series) > MAX_SERIES:
                plan.avisos.append(f"{e.origen}: {len(series)} series, sólo se importan {MAX_SERIES}")
                series = series[:MAX_SERIES]
            if not series:
                continue
            eid = uuid.uuid5(sid, f"ejercicio:{pos}")
            dto["exercises"].append({
                "id": str(eid),
                "exerciseId": ejercicio_id,
                "exerciseName": None,
                "notes": _notas_ejercicio(e)[:500],
                "sets": [{
                    "id": str(uuid.uuid5(eid, f"serie:{i}")),
                    "setType": p.type,
                    "weightKg": float(p.weight_kg),
                    "reps": p.reps,
                    "rir": None if rir is None else float(rir),
                    "rawInput": p.raw[:200],
                    "performedAt": None,
                } for i, (p, rir) in enumerate(series)],
            })
        if dto["exercises"]:
            plan.sesiones.append(dto)
    return plan


def _notas_ejercicio(e) -> str:
    partes = [e.raw, *e.comentarios]
    if e.calentamientos:
        partes.append(f"{e.calentamientos} series de calentamiento sin repeticiones apuntadas")
    if e.incompletas:
        partes.append(f"{e.incompletas} series sin repeticiones apuntadas")
    return " · ".join(partes)


def resolver_ids(api: Api, nombres: set[str]) -> tuple[dict[str, int], list[str]]:
    ids, faltan = {}, []
    for nombre in sorted(nombres):
        i = api.id_ejercicio(nombre)
        if i is None:
            faltan.append(nombre)
        else:
            ids[nombre] = i
    return ids, faltan


def ejecutar(api: Api, plan: Plan, ids: dict[str, int], progreso=lambda texto: None) -> None:
    for alias, nombre in plan.alias:
        if nombre in ids:
            api.aprender_alias(ids[nombre], alias)
    for n, sesion in enumerate(plan.sesiones, start=1):
        api.guardar_sesion(sesion)
        if n % 25 == 0 or n == len(plan.sesiones):
            progreso(f"{n}/{len(plan.sesiones)} sesiones guardadas")
