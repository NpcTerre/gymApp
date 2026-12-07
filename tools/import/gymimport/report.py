"""Informe en Markdown de lo que se ha entendido de las notas."""

from __future__ import annotations

from .mapping import Decision, Fila, Ignorado
from .notes import Lectura


def generar(lectura: Lectura, filas: list[Fila], decisiones: dict[str, Decision], errores: list[str]) -> str:
    sesiones = lectura.sesiones
    ejercicios = sum(len(s.ejercicios) for s in sesiones)
    series = sum(len(e.series) for s in sesiones for e in s.ejercicios)
    pendientes = [f for f in filas if decisiones.get(f.clave) is None]
    ignorados = [f for f in filas if isinstance(decisiones.get(f.clave), Ignorado)]
    resueltas = len(filas) - len(pendientes) - len(ignorados)
    deducidas = [s for s in sesiones if s.anio_deducido]

    out = ["# Informe de importación", ""]
    if sesiones:
        out.append(f"- **{len(sesiones)} sesiones** del {sesiones[0].fecha:%d/%m/%Y} "
                   f"al {sesiones[-1].fecha:%d/%m/%Y}, {ejercicios} ejercicios y {series} series")
    else:
        out.append("- No se ha encontrado ninguna sesión")
    out += [
        f"- {lectura.lineas} líneas leídas, {len(lectura.avisos)} avisos",
        f"- **{len(filas)} nombres distintos**: {resueltas} asignados, {len(ignorados)} ignorados, "
        f"**{len(pendientes)} pendientes**",
        "",
    ]
    if errores:
        out += ["## Valores de `ejercicio` que no existen", ""]
        out += [f"- {e}" for e in errores] + [""]
    if pendientes:
        out += [
            "## Nombres pendientes",
            "",
            "Escribe en la columna `ejercicio` de `nombres.csv` el ejercicio del catálogo, "
            "`ok` para aceptar la sugerencia o `ignorar`. Después vuelve a ejecutar `analizar`.",
            "",
            "| Rutina | Texto en las notas | Veces | Sugerencia | Similitud | Otras |",
            "|---|---|---:|---|---:|---|",
        ]
        out += [f"| {_md(f.rutina) or '—'} | {_md(f.texto)} | {f.veces} | {_md(f.sugerencia) or '—'} | {f.similitud or '—'} | "
                f"{_md(f.otras) or '—'} |" for f in pendientes]
        out.append("")
    if deducidas:
        out += ["## Fechas sin año", "",
                f"{len(deducidas)} fechas no llevaban año y se ha deducido del contexto. Revisa por ejemplo:", ""]
        out += [f"- {s.fecha:%d/%m/%Y} ({s.origen})" for s in deducidas[:10]] + [""]
    if lectura.avisos:
        out += ["## Avisos", "", "| Dónde | Línea | Motivo |", "|---|---|---|"]
        out += [f"| {a.origen} | `{_md(a.texto)}` | {_md(a.motivo)} |" for a in lectura.avisos]
        out.append("")
    return "\n".join(out)


def _md(texto: str) -> str:
    return (texto or "").replace("|", "\\|").replace("`", "'")
