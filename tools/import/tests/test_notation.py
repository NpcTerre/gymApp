"""Mismos casos que NotationParserTest.java: las dos implementaciones deben coincidir."""
from decimal import Decimal

import pytest

from gymimport import notation
from gymimport.notation import CALENTAMIENTO, EFECTIVA


def test_formato_del_bloc_de_notas():
    line = notation.parse("Press Plano Libre 40-10/50-8/45-8")
    assert line.exercise_text == "press plano libre"
    assert line.warnings == ()
    assert [(s.weight_kg, s.reps) for s in line.sets] == [(Decimal(40), 10), (Decimal(50), 8), (Decimal(45), 8)]
    assert all(s.type == EFECTIVA and s.rir is None for s in line.sets)


@pytest.mark.parametrize("entrada, nombre, peso, reps, veces", [
    ("press banca 60x8", "press banca", "60", 8, 1),
    ("press banca 60 x 8", "press banca", "60", 8, 1),
    ("Press banca: 60*8", "press banca", "60", 8, 1),
    ("press banca - 60-8", "press banca", "60", 8, 1),
    ("press banca 62,5-6", "press banca", "62.5", 6, 1),
    ("press banca 62.5kg x 6", "press banca", "62.5", 6, 1),
    ("remo barra 3x10@60", "remo barra", "60", 10, 3),
    ("remo barra 3 x 10 @ 60kg", "remo barra", "60", 10, 3),
    ("sentadilla 100-5x3", "sentadilla", "100", 5, 3),
    ("sentadilla 100x5x3", "sentadilla", "100", 5, 3),
    ("dominadas 10", "dominadas", "0", 10, 1),
    ("dominadas +10-6", "dominadas", "10", 6, 1),
    ("prensa 45 200-10", "prensa 45", "200", 10, 1),
])
def test_variantes_habituales(entrada, nombre, peso, reps, veces):
    line = notation.parse(entrada)
    assert line.warnings == ()
    assert line.exercise_text == nombre
    assert len(line.sets) == veces
    assert all(s.weight_kg == Decimal(peso) and s.reps == reps for s in line.sets)


def test_rir_y_rpe_pegados_o_sueltos():
    line = notation.parse("press banca 60-8r2 / 62,5-6 rir 1 / 65-4 rpe9.5")
    assert line.warnings == ()
    assert [s.rir for s in line.sets] == [Decimal(2), Decimal(1), Decimal("0.5")]


def test_calentamiento():
    line = notation.parse("sentadilla c40-10 c60-5 100-5x2")
    assert [s.type for s in line.sets] == [CALENTAMIENTO, CALENTAMIENTO, EFECTIVA, EFECTIVA]


def test_solo_repeticiones_es_peso_corporal():
    line = notation.parse("Dominadas 10/8/7")
    assert line.exercise_text == "dominadas"
    assert [s.reps for s in line.sets] == [10, 8, 7]
    assert all(s.weight_kg == 0 for s in line.sets)


def test_guarda_el_texto_original():
    line = notation.parse("curl z 30-10 r2")
    assert [s.raw for s in line.sets] == ["30-10 r2"]
    assert line.raw == "curl z 30-10 r2"


def test_avisa_en_vez_de_descartar():
    line = notation.parse("press banca 60-8 / sesenta por ocho / 0-500")
    assert len(line.sets) == 1
    assert len(line.warnings) == 4  # "sesenta", "por", "ocho", "0-500"


def test_lineas_incompletas():
    assert "Falta el nombre del ejercicio" in notation.parse("60-8/60-8").warnings
    assert "No hay ninguna serie" in notation.parse("press banca").warnings
    assert notation.parse("").sets == ()
