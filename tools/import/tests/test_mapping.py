from datetime import date

import pytest

from gymimport import catalog, mapping, notes
from gymimport.mapping import IGNORADO


@pytest.fixture(scope="module")
def cat():
    return catalog.cargar_sql()


@pytest.fixture
def sesiones():
    return notes.leer_texto("""1/2/2024
Press Plano Libre 40-10
pres banca 45-8
2/2/2024
press plano libre 50-8
abs bici 20/20
""").sesiones


def test_agrupa_nombres_y_sugiere(sesiones, cat):
    filas = {f.texto: f for f in mapping.construir(sesiones, cat)}
    assert filas["press plano libre"].veces == 2
    assert filas["press plano libre"].ejercicio == "Press banca con barra"  # exacta: ya asignada
    assert filas["pres banca"].sugerencia == "Press banca con barra"
    assert filas["pres banca"].ejercicio == ""                             # difusa: la decide el usuario
    assert filas["abs bici"].sugerencia == ""
    assert (filas["press plano libre"].primera_vez, filas["press plano libre"].ultima_vez) == \
        (date(2024, 2, 1).isoformat(), date(2024, 2, 2).isoformat())


def test_pendientes_primero(sesiones, cat):
    filas = mapping.construir(sesiones, cat)
    assert [bool(f.ejercicio) for f in filas] == sorted(bool(f.ejercicio) for f in filas)


def test_conserva_las_decisiones_anteriores(sesiones, cat, tmp_path):
    filas = mapping.construir(sesiones, cat)
    for f in filas:
        if f.texto == "abs bici":
            f.ejercicio = "ignorar"
        if f.texto == "pres banca":
            f.ejercicio = "ok"
    ruta = tmp_path / "nombres.csv"
    mapping.guardar(filas, ruta)

    nuevas = {f.texto: f for f in mapping.construir(sesiones, cat, mapping.leer(ruta))}
    assert nuevas["abs bici"].ejercicio == "ignorar"
    assert nuevas["pres banca"].ejercicio == "ok"


@pytest.mark.parametrize("valor, esperado", [
    ("Press banca con barra", "Press banca con barra"),
    ("banca", "Press banca con barra"),         # vale cualquier alias
    ("ok", "Press banca con barra"),
    ("", None),
])
def test_decidir(cat, valor, esperado):
    fila = mapping.Fila("pres banca", 1, "", "", "", sugerencia="Press banca con barra", ejercicio=valor)
    decision, error = mapping.decidir(fila, cat)
    assert error is None
    assert (decision.nombre if decision else None) == esperado


def test_decidir_ignorar_y_errores(cat):
    fila = mapping.Fila("abs bici", 1, "", "", "", ejercicio="IGNORAR")
    assert mapping.decidir(fila, cat) == (IGNORADO, None)
    fila.ejercicio = "bicicleta abdominal"
    decision, error = mapping.decidir(fila, cat)
    assert decision is None and "no está en el catálogo" in error
    fila.ejercicio = "ok"
    assert "no hay sugerencia" in mapping.decidir(fila, cat)[1]


def test_lee_csv_con_comas(tmp_path, cat):
    ruta = tmp_path / "nombres.csv"
    ruta.write_text("texto,veces,ejercicio\nbanca,3,Press banca con barra\n", encoding="utf-8")
    [f] = mapping.leer(ruta)
    assert (f.texto, f.veces, f.ejercicio) == ("banca", 3, "Press banca con barra")
