"""Compara el parser de Python con el NotationParser.java real línea a línea.

Compila las clases del parser con javac (sin Maven ni Spring) y pasa miles de
líneas generadas al azar por las dos implementaciones. Si no hay JDK, se salta.
"""
import random
import shutil
import subprocess
from decimal import Decimal
from pathlib import Path

import pytest

from gymimport import notation
from gymimport.catalog import RAIZ_REPO

JAVA = RAIZ_REPO / "backend/src/main/java/com/npcterre/gymapp"
FUENTES = [JAVA / "quicklog/NotationParser.java", JAVA / "quicklog/ParsedLine.java",
           JAVA / "quicklog/ParsedSet.java", JAVA / "workout/SetType.java",
           Path(__file__).parent / "java/VolcarParser.java"]

TROZOS = ["press", "banca", "Press Plano Libre", "Pájaros", "40-10", "50-8", "62,5-6", "60 x 8", "3x10@60",
          "3 x 10 @ 60kg", "c40-10", "w20-5", "+10-6", "10", "8", "r2", "rir 1", "rpe8", "rpe 9.5", "100-5x3",
          "/", ";", "|", ",", "kg", "62.5kg", "x", "@", "-", ":", "sesenta", "0-500", "45", "200-10", "12",
          "dominadas", "×", "*", "r", "10x5x3", "Curl Z", "1,5", "2kg x 10", "rpe12", "21x3", "0", "101"]


def _num(d: Decimal | None) -> str:
    if d is None:
        return "-"
    s = format(d.normalize(), "f")
    return s


def _volcar(linea: str) -> str:
    r = notation.parse(linea)
    series = "".join(f"{_num(s.weight_kg)},{s.reps},{_num(s.rir)},{s.type},{s.raw};" for s in r.sets)
    return f"{r.exercise_text}|{series}|{'~'.join(r.warnings)}"


@pytest.mark.skipif(shutil.which("javac") is None, reason="hace falta un JDK")
def test_mismo_resultado_que_el_backend(tmp_path):
    rnd = random.Random(2023)
    lineas = [" ".join(rnd.choice(TROZOS) for _ in range(rnd.randint(1, 7))) for _ in range(3000)]
    lineas += (Path(__file__).parents[1] / "ejemplos/notas_ficticias.txt").read_text(encoding="utf-8").splitlines()
    entrada = tmp_path / "lineas.txt"
    entrada.write_text("\n".join(lineas) + "\n", encoding="utf-8")

    subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(tmp_path / "out"), *map(str, FUENTES)],
                   check=True, capture_output=True)
    java = subprocess.run(["java", "-Dfile.encoding=UTF-8", "-cp", str(tmp_path / "out"), "VolcarParser",
                           str(entrada)], check=True, capture_output=True).stdout.decode("utf-8").splitlines()

    assert len(java) == len(lineas)
    distintas = [(l, j, _volcar(l)) for l, j in zip(lineas, java) if j != _volcar(l)]
    assert distintas == []
