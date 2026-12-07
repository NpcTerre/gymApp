from datetime import date
from decimal import Decimal

from gymimport import notes


def leer(texto, anio=None):
    return notes.leer_texto(texto, "notas.txt", anio)


def test_sesiones_con_etiqueta_y_ejercicios():
    r = leer("""
12/09/2023 Pecho
Press Plano Libre 40-10/50-8/45-8
Fondos 10/9/8

14/9
Espalda
Dominadas 8/7/6
""")
    assert [(s.fecha, s.etiqueta) for s in r.sesiones] == [(date(2023, 9, 12), "Pecho"), (date(2023, 9, 14), "Espalda")]
    assert [e.texto for e in r.sesiones[0].ejercicios] == ["press plano libre", "fondos"]
    assert r.sesiones[1].anio_deducido
    assert r.avisos == []


def test_nombre_y_series_en_lineas_distintas():
    r = leer("1/2/2024\nPress militar\n30-8/32,5-6\n")
    [e] = r.sesiones[0].ejercicios
    assert e.texto == "press militar"
    assert [s.weight_kg for s in e.series] == [Decimal(30), Decimal("32.5")]
    assert e.origen == "notas.txt:2"


def test_linea_solo_con_series_continua_el_ejercicio_anterior():
    r = leer("1/2/2024\nPress banca 60-8\n65-6/65-5\n")
    [e] = r.sesiones[0].ejercicios
    assert [s.reps for s in e.series] == [8, 6, 5]
    assert r.avisos == []


def test_mismo_dia_dos_veces_se_une():
    r = leer("1/2/2024\nPress banca 60-8\n1/2/2024\nRemo barra 50-10\n")
    assert len(r.sesiones) == 1
    assert len(r.sesiones[0].ejercicios) == 2


def test_lo_que_no_se_entiende_va_a_avisos():
    r = leer("""Press banca 60-8
1/2/2024
press banca 60-8 / sesenta
Me dolía el hombro
Remo 50-10
""")
    motivos = [a.motivo for a in r.avisos]
    assert "Sin fecha: no se importa" in motivos
    assert "Línea sin series: no se importa" in motivos
    banca, remo = r.sesiones[0].ejercicios
    assert (banca.texto, banca.comentarios) == ("press banca", ["sesenta"])  # texto suelto -> comentario
    assert remo.texto == "remo"


def test_fecha_sin_anio_usa_el_parametro():
    r = leer("12/3\nSentadilla 100-5\n", anio=2022)
    assert r.sesiones[0].fecha == date(2022, 3, 12)


def test_fecha_sin_anio_y_sin_parametro_avisa():
    r = leer("12/3\nSentadilla 100-5\n")
    assert r.sesiones == []
    assert any("--anio" in a.motivo for a in r.avisos)


def test_sesion_vacia_no_se_importa():
    r = leer("1/2/2024\nPierna\n2/2/2024\nSentadilla 100-5\n")
    assert [s.fecha for s in r.sesiones] == [date(2024, 2, 2)]
    assert any("sin ejercicios" in a.motivo for a in r.avisos)


def test_fecha_en_el_nombre_del_fichero(tmp_path):
    (tmp_path / "2023-03-12 pierna.txt").write_text("Sentadilla 100-5x3\n", encoding="utf-8")
    (tmp_path / "otra.txt").write_text("13/03/2023\nPrensa 200-10\n", encoding="utf-8")
    r = notes.leer_rutas([tmp_path])
    assert [(s.fecha, s.etiqueta) for s in r.sesiones] == [(date(2023, 3, 12), "pierna"), (date(2023, 3, 13), None)]


EJEMPLO_MD = __import__("pathlib").Path(__file__).resolve().parents[1] / "ejemplos" / "rutina_empuje_ficticia.md"


def test_nota_del_movil_por_rutina():
    r = notes.leer_rutas([EJEMPLO_MD], anio=2025)
    assert [(s.fecha, s.rutina) for s in r.sesiones] == [
        (date(2025, 11, 3), "Empuje"), (date(2025, 11, 10), "Empuje"),
        (date(2025, 12, 29), "Empuje"), (date(2026, 1, 8), "Empuje")]       # pasa de año solo
    primera = r.sesiones[0]
    assert primera.etiqueta == "Empuje"
    assert "Calentamiento" in primera.notas
    assert [e.texto for e in primera.ejercicios] == ["multi", "aperturas", "laterales máquina", "tríceps v"]
    assert primera.ejercicios[0].calentamientos == 3
    assert primera.ejercicios[3].incompletas == 1 and primera.ejercicios[3].comentarios == ["codo raro"]


def test_fecha_y_ejercicio_en_la_misma_linea():
    r = notes.leer_rutas([EJEMPLO_MD], anio=2025)
    s = r.sesiones[1]
    assert [e.texto for e in s.ejercicios] == ["multi", "aperturas", "pecho bajo", "por encima"]
    assert len(s.ejercicios[3].series) == 3   # nombre y series en dos líneas


def test_bloque_sin_fecha_no_se_mezcla_con_la_sesion_anterior():
    r = notes.leer_rutas([EJEMPLO_MD], anio=2025)
    diciembre = r.sesiones[2]
    assert [e.texto for e in diciembre.ejercicios] == ["multi", "katana"]
    sin_fecha = [a.texto for a in r.avisos if a.motivo == "Sin fecha: no se importa"]
    assert sin_fecha == ["Gimnasio de vacaciones el jueves", "Pecho", "Multi 0/20/40-8", "Aperturas 55-10"]


def test_superserie_y_notas_de_la_fecha():
    r = notes.leer_rutas([EJEMPLO_MD], anio=2025)
    enero = r.sesiones[3]
    assert enero.notas == ["vuelta de vacaciones"]
    assert [e.texto for e in enero.ejercicios] == ["multi inclinado", "tríceps v", "laterales"]


def test_la_misma_fecha_en_dos_rutinas_son_dos_sesiones():
    r = leer("# Pierna\n1/2/2024\nPrensa 200-10\n# Torso\n1/2/2024\nRemo barra 60-8\n")
    assert [(s.rutina, s.ejercicios[0].texto) for s in r.sesiones] == [("Pierna", "prensa"), ("Torso", "remo barra")]
