"""Notación libre de las notas antiguas (ejemplos inventados)."""
from decimal import Decimal

import pytest

from gymimport import dialecto
from gymimport.dialecto import DROPSET
from gymimport.notation import EFECTIVA


def una(linea):
    r = dialecto.interpretar(linea)
    assert len(r.ejercicios) == 1, r
    return r.ejercicios[0], r


def pesos_reps(e):
    return [(s.weight_kg, s.reps) for s in e.series]


def test_numeros_sueltos_antes_de_las_series_son_calentamiento():
    e, r = una("Multi 0/10/20/40-8/40-6")
    assert e.nombre == "multi"
    assert [str(c) for c in e.calentamientos] == ["0", "10", "20"]
    assert pesos_reps(e) == [(Decimal(40), 8), (Decimal(40), 6)]
    assert r.avisos == []


def test_solo_numeros_son_repeticiones_como_en_la_app():
    e, _ = una("Dominadas 10/8/7")
    assert pesos_reps(e) == [(Decimal(0), 10), (Decimal(0), 8), (Decimal(0), 7)]
    assert e.calentamientos == []


@pytest.mark.parametrize("linea, peso", [
    ("Press 32’5-6", "32.5"), ("Press 32'5-6", "32.5"), ("Press 32,5-6", "32.5"), ("Press 32.5-6", "32.5"),
])
def test_decimales(linea, peso):
    e, _ = una(linea)
    assert pesos_reps(e) == [(Decimal(peso), 6)]


def test_media_repeticion_cuenta_las_completas():
    e, _ = una("Jalón 80-9’5")
    assert pesos_reps(e) == [(Decimal(80), 9)]
    assert e.series[0].raw == "80-9.5"


@pytest.mark.parametrize("token", ["50-12-2p", "50-12-3a", "50-12-2ay", "50-12-4ayuda", "50-12-2h", "50-12p", "50-12-4"])
def test_parciales_y_ayudas_no_cambian_las_repeticiones(token):
    e, r = una(f"Laterales {token}")
    assert pesos_reps(e) == [(Decimal(50), 12)]
    assert e.series[0].raw == token
    assert r.avisos == []


def test_drop_sets():
    e, r = una("Laterales 40-12/40-9d25-8d")
    assert pesos_reps(e) == [(Decimal(40), 12), (Decimal(40), 9), (Decimal(25), 8)]
    assert [s.type for s in e.series] == [EFECTIVA, EFECTIVA, DROPSET]
    assert r.avisos == []


def test_drop_set_encadenado_sin_d():
    e, _ = una("Femoral 60-8-45-7-30-7")
    assert pesos_reps(e) == [(Decimal(60), 8), (Decimal(45), 7), (Decimal(30), 7)]
    assert [s.type for s in e.series] == [EFECTIVA, DROPSET, DROPSET]


def test_drop_set_con_parciales_al_final():
    e, r = una("Extensiones 80-7d50-5d-2p")
    assert pesos_reps(e) == [(Decimal(80), 7), (Decimal(50), 5)]
    assert r.avisos == []


def test_comentarios_entre_parentesis():
    e, r = una("Militar 20-10(me temblaban los codos)/20-8 (buena)")
    assert pesos_reps(e) == [(Decimal(20), 10), (Decimal(20), 8)]
    assert e.comentarios == ["me temblaban los codos", "buena"]
    assert r.avisos == []


def test_parentesis_sin_cerrar():
    e, _ = una("Press 35-9/35-7(muy alto/30-8")
    assert pesos_reps(e) == [(Decimal(35), 9), (Decimal(35), 7), (Decimal(30), 8)]
    assert e.comentarios == ["muy alto"]


def test_serie_sin_repeticiones():
    e, r = una("Por encima 50-12/50-10/50-")
    assert len(e.series) == 2
    assert e.incompletas == 1
    assert r.avisos == []


def test_nombre_y_series_pegados_y_guiones_raros():
    e, _ = una("Katana25-6/20–9/20~9")
    assert e.nombre == "katana"
    assert pesos_reps(e) == [(Decimal(25), 6), (Decimal(20), 9), (Decimal(20), 9)]


def test_nombre_con_numero_y_barra_pegada():
    e, _ = una("M2/40/60-10")
    assert e.nombre == "m2"
    assert pesos_reps(e) == [(Decimal(60), 10)]


def test_texto_suelto_tras_las_series_es_comentario():
    e, r = una("Gemelo 50-15 muy controladas 50-14")
    assert len(e.series) == 2
    assert e.comentarios == ["muy controladas"]
    assert r.avisos == []


def test_calentamiento_en_el_nombre_se_quita():
    e, _ = una("Abductores calentamiento 40/60-10")
    assert e.nombre == "abductores"


def test_superserie():
    r = dialecto.interpretar("Tríceps V Bi serie laterales 65-10 10-12/ 65-8 10-10-3p")
    a, b = r.ejercicios
    assert (a.nombre, pesos_reps(a)) == ("tríceps v", [(Decimal(65), 10), (Decimal(65), 8)])
    assert (b.nombre, pesos_reps(b)) == ("laterales", [(Decimal(10), 12), (Decimal(10), 10)])


def test_bi_sin_superserie_es_parte_del_nombre():
    e, _ = una("Remo bi 70-8/65-9")
    assert e.nombre == "remo bi"
    assert len(e.series) == 2


def test_rir_y_gramatica_de_la_app():
    e, _ = una("Press 60-8 r2/3x10@50/100-5x2")
    assert [s.rir for s in e.series][:1] == [Decimal(2)]
    assert len(e.series) == 6


@pytest.mark.parametrize("linea, aviso", [
    ("Prensa 20510/205-8", "no parece un peso"),
    ("Remo 55-b7d40-6", 'No entiendo "55-b7d40-6"'),
    ("Hip thrust 90-9s70-8d", 'No entiendo "s70-8d"'),
])
def test_avisa_de_lo_que_no_entiende(linea, aviso):
    r = dialecto.interpretar(linea)
    assert any(aviso in a for a in r.avisos)
