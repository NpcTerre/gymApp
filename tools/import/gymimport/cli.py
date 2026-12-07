"""Línea de comandos.

    python -m gymimport analizar NOTAS... [--salida DIR] [--anio 2023]
    python -m gymimport cargar [--salida DIR] [--api URL] [--usuario U] [--simular]
    python -m gymimport deshacer [--api URL] [--usuario U] [--si]

La contraseña se pide por teclado (no queda en el historial de la terminal) o
se lee de la variable de entorno GYMAPP_CONTRASENA.
"""

from __future__ import annotations

import argparse
import getpass
import os
import sys
from datetime import date, time
from pathlib import Path

from . import catalog, loader, mapping, notes, report, store
from .catalog import Ejercicio

SALIDA_POR_DEFECTO = catalog.RAIZ_REPO / "datos-privados" / "importacion"


def main(argv: list[str] | None = None) -> int:
    comun = argparse.ArgumentParser(add_help=False)
    comun.add_argument("--salida", type=Path, default=SALIDA_POR_DEFECTO,
                   help="carpeta de trabajo (por defecto datos-privados/importacion, ignorada por git)")
    comun.add_argument("--catalogo", type=Path, default=catalog.MIGRACIONES,
                   help="carpeta (o fichero) de migraciones SQL con el catálogo de ejercicios")
    p = argparse.ArgumentParser(prog="gymimport", description="Importa las notas antiguas del gimnasio a gymApp.")
    sub = p.add_subparsers(dest="comando", required=True)

    a = sub.add_parser("analizar", parents=[comun], help="lee las notas y genera sesiones.json, nombres.csv e informe.md")
    a.add_argument("notas", nargs="+", type=Path, help="ficheros .txt o carpetas con .txt")
    a.add_argument("--anio", type=int, help="año para las fechas sin año antes de la primera que lo tenga")

    c = sub.add_parser("cargar", parents=[comun], help="envía las sesiones al backend")
    c.add_argument("--api", default="http://localhost:8080", help="URL del backend (p. ej. https://gymapp-xxxx.onrender.com)")
    c.add_argument("--usuario", default=os.environ.get("GYMAPP_USUARIO"),
                   help="usuario de la app (o GYMAPP_USUARIO); la contraseña se pide o se lee de GYMAPP_CONTRASENA")
    c.add_argument("--simular", action="store_true", help="no llama al backend: escribe carga.json")
    c.add_argument("--parcial", action="store_true", help="carga aunque queden nombres pendientes (se omiten)")
    c.add_argument("--hora", default="19:00", help="hora local a la que se asume cada sesión (HH:MM)")
    c.add_argument("--zona", default="Europe/Madrid", help="zona horaria de las notas")

    d = sub.add_parser("deshacer", parents=[comun],
                       help="borra del backend las sesiones creadas por el importador (no toca las de la app)")
    d.add_argument("--api", default="http://localhost:8080", help="URL del backend")
    d.add_argument("--usuario", default=os.environ.get("GYMAPP_USUARIO"), help="usuario de la app")
    d.add_argument("--si", action="store_true", help="no pedir confirmación")

    args = p.parse_args(argv)
    if args.comando == "deshacer":
        return deshacer(args)
    args.salida.mkdir(parents=True, exist_ok=True)
    cat = catalog.cargar_sql(args.catalogo)
    return analizar(args, cat) if args.comando == "analizar" else cargar(args, cat)


def analizar(args, cat: catalog.Catalogo) -> int:
    lectura = notes.leer_rutas(args.notas, args.anio)
    ruta_nombres = args.salida / "nombres.csv"
    filas = mapping.construir(lectura.sesiones, cat, mapping.leer(ruta_nombres))
    decisiones, errores = mapping.decisiones(filas, cat)

    store.guardar(lectura.sesiones, args.salida / "sesiones.json")
    mapping.guardar(filas, ruta_nombres)
    (args.salida / "informe.md").write_text(report.generar(lectura, filas, decisiones, errores), encoding="utf-8")

    futuras = [s for s in lectura.sesiones if s.fecha > date.today()]
    if futuras:
        print(f"Aviso: {len(futuras)} sesiones tienen fecha futura (la primera, {futuras[0].fecha:%d/%m/%Y}). "
              f"¿El año de --anio es el correcto?", file=sys.stderr)
    pendientes = sum(1 for d in decisiones.values() if d is None)
    print(f"{len(lectura.sesiones)} sesiones, {len(filas)} nombres distintos, {pendientes} pendientes, "
          f"{len(lectura.avisos)} avisos.")
    print(f"Revisa {args.salida / 'informe.md'} y completa {ruta_nombres}.")
    if pendientes == 0 and not errores:
        print("Todo asignado: ya puedes ejecutar `cargar`.")
    return 0


def _entrar(args) -> "loader.ApiHttp":
    api = loader.ApiHttp(args.api)
    usuario = args.usuario or input("Usuario: ").strip()
    contrasena = os.environ.get("GYMAPP_CONTRASENA") or getpass.getpass("Contraseña: ")
    print(f"Entrando en {args.api} (si el servidor estaba dormido puede tardar ~1 min)...")
    api.entrar(usuario, contrasena)
    return api


def deshacer(args) -> int:
    """Borra sólo las sesiones que creó el importador (ver ``loader.es_importada``).
    No depende de sesiones.json: sirve aunque se haya vuelto a analizar con otro año."""
    try:
        api = _entrar(args)
        todas = api.listar_sesiones()
    except loader.ErrorLogin as e:
        print(f"No se ha podido entrar: {e}", file=sys.stderr)
        return 1
    except OSError as e:
        print(f"No se puede conectar con {args.api}: {e}", file=sys.stderr)
        return 1
    importadas = sorted((s for s in todas if loader.es_importada(s)), key=lambda s: s["startedAt"])
    if not importadas:
        print(f"No hay sesiones importadas que borrar ({len(todas)} sesiones en total, ninguna del importador).")
        return 0
    print(f"{len(importadas)} sesiones importadas, del {importadas[0]['startedAt'][:10]} "
          f"al {importadas[-1]['startedAt'][:10]}. Se conservan las otras {len(todas) - len(importadas)} "
          f"(las apuntadas desde la app).")
    if not args.si and input("¿Borrarlas? Escribe 'si' para confirmar: ").strip().lower() not in ("si", "sí"):
        print("No se ha borrado nada.")
        return 1
    for n, s in enumerate(importadas, start=1):
        api.borrar_sesion(s["id"])
        if n % 25 == 0 or n == len(importadas):
            print(f"{n}/{len(importadas)} sesiones borradas")
    return 0


def cargar(args, cat: catalog.Catalogo) -> int:
    ruta_sesiones = args.salida / "sesiones.json"
    if not ruta_sesiones.exists():
        print(f"No existe {ruta_sesiones}: ejecuta antes `analizar`.", file=sys.stderr)
        return 2
    sesiones = store.leer(ruta_sesiones)
    filas = mapping.leer(args.salida / "nombres.csv")
    decisiones, errores = mapping.decisiones(filas, cat)
    if errores:
        print("Hay valores en nombres.csv que no existen en el catálogo:", *errores, sep="\n  ", file=sys.stderr)
        return 1

    zona = _zona(args.zona)
    hora = time.fromisoformat(args.hora)
    nombres = {d.nombre for d in decisiones.values() if isinstance(d, Ejercicio)}
    api = None
    if args.simular:
        # Sin backend: ids provisionales en el orden del catálogo (el mismo que en una base de datos recién creada).
        posiciones = {e.nombre: i for i, e in enumerate(cat.ejercicios, start=1)}
        ids = {n: posiciones[n] for n in nombres}
    else:
        try:
            api = _entrar(args)
            ids, faltan = loader.resolver_ids(api, nombres)
        except loader.ErrorLogin as e:
            print(f"No se ha podido entrar: {e}", file=sys.stderr)
            return 1
        except OSError as e:
            print(f"No se puede conectar con {args.api}: {e}", file=sys.stderr)
            return 1
        for n in faltan:
            print(f"Aviso: el backend no tiene el ejercicio \"{n}\"", file=sys.stderr)

    plan = loader.planificar(sesiones, filas, decisiones, cat, ids, hora, zona)
    for aviso in plan.avisos:
        print(f"Aviso: {aviso}", file=sys.stderr)
    if plan.pendientes and not args.parcial:
        print(f"Quedan {len(plan.pendientes)} nombres sin asignar en nombres.csv "
              f"(o usa --parcial para cargar el resto):", file=sys.stderr)
        for texto, veces in sorted(plan.pendientes.items(), key=lambda x: -x[1])[:15]:
            print(f"  {texto} ({veces})", file=sys.stderr)
        return 1

    resumen = (f"{len(plan.sesiones)} sesiones, {plan.series} series, {len(plan.alias)} alias nuevos, "
               f"{plan.ignorados} ejercicios ignorados, {sum(plan.pendientes.values())} pendientes omitidos")
    if args.simular:
        import json
        destino = args.salida / "carga.json"
        destino.write_text(json.dumps({"alias": plan.alias, "sesiones": plan.sesiones}, ensure_ascii=False,
                                      indent=1), encoding="utf-8")
        print(f"Simulación: {resumen}. Cuerpos de las peticiones en {destino}.")
        return 0

    loader.ejecutar(api, plan, ids, progreso=print)
    print(f"Cargado: {resumen}.")
    return 0


def _zona(nombre: str):
    from zoneinfo import ZoneInfo, ZoneInfoNotFoundError
    try:
        return ZoneInfo(nombre)
    except ZoneInfoNotFoundError:
        sys.exit(f"Zona horaria desconocida: {nombre}. En Windows instala tzdata: py -m pip install tzdata")


if __name__ == "__main__":
    raise SystemExit(main())
