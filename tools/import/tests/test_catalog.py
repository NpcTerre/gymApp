import pytest

from gymimport import catalog
from gymimport.catalog import normalizar, similitud


@pytest.fixture(scope="module")
def cat():
    return catalog.cargar_sql()


def test_normaliza_como_gym_normalize():
    assert normalizar("  Jalón  al PECHO!! ") == "jalon al pecho"
    assert normalizar("Extensión de tríceps (polea)") == "extension de triceps polea"


def test_similitud_como_pg_trgm():
    # Ejemplo de la documentación de PostgreSQL: similarity('word', 'two words') = 0.363636
    assert similitud("word", "two words") == pytest.approx(0.363636, abs=1e-6)
    assert similitud("press banca", "press banca") == 1.0
    assert similitud("", "banca") == 0.0


def test_lee_el_catalogo_de_la_migracion(cat):
    assert len(cat.ejercicios) >= 60
    banca = cat.exacto("press plano libre")
    assert banca.nombre == "Press banca con barra"
    assert banca.musculo == "pecho"
    assert "bench" in banca.alias


def test_busqueda_exacta_sin_tildes_ni_mayusculas(cat):
    [c] = cat.buscar("JALON AL PECHO")
    assert c.exacta
    assert c.ejercicio.nombre == "Jalón al pecho agarre prono"     # V10: nombre antiguo como alias


def test_busqueda_difusa_tolera_erratas(cat):
    candidatos = cat.buscar("pres plano libr")
    assert candidatos[0].ejercicio.nombre == "Press banca con barra"
    assert not candidatos[0].exacta
    assert candidatos == sorted(candidatos, key=lambda c: -c.puntuacion)


def test_sin_parecido_no_sugiere_nada(cat):
    assert cat.buscar("abs bici") == []


def test_ningun_alias_apunta_a_dos_ejercicios(cat):
    # En PostgreSQL lo garantiza ux_alias_owner_norm: si esto falla, la migración también fallaría.
    assert cat.alias_repetidos() == {}


def test_lee_las_migraciones_en_orden(cat):
    assert cat.exacto("katana").nombre == "Extensión de tríceps katana en polea"      # V4: ejercicio nuevo
    assert cat.exacto("posterior máquina").nombre == "Contractora inversa"           # V4: alias nuevo
    assert cat.exacto("pec deck inverso").nombre == "Contractora inversa"            # V2 se conserva


def test_move_aliases_pasa_el_alias_de_un_ejercicio_a_otro(cat):
    # V7: "remo hammer" deja de ser el remo en máquina genérico (de placas)
    assert cat.exacto("remo hammer").nombre == "Remo iso-lateral en máquina de discos"
    assert "remo hammer" not in cat.exacto("remo maquina").alias
    assert cat.exacto("remo maquina").nombre == "Remo en máquina"


def test_triceps_a_una_mano_separado_del_bilateral(cat):
    assert cat.exacto("triceps unilateral").nombre == "Extensión de tríceps en polea a una mano"
    assert cat.exacto("tríceps polea").nombre == "Extensión de tríceps en polea"


def test_jalon_por_tipo_de_agarre(cat):
    assert cat.exacto("jalon prono").nombre == "Jalón al pecho agarre prono"
    assert cat.exacto("jalon neutro").nombre == "Jalón al pecho agarre neutro"
    assert cat.exacto("jalon supino").nombre == "Jalón al pecho agarre supino"
    assert cat.exacto("jalon triangulo").nombre == "Jalón agarre estrecho"
    assert cat.exacto("Jalón al pecho") is cat.exacto("Jalón al pecho agarre prono")


def test_curl_predicador_en_maquina_de_discos(cat):
    e = cat.exacto("predicador discos")
    assert e.nombre == "Curl predicador en máquina de discos"
    assert e.material == "maquina_discos"
    assert cat.exacto("curl predicador").nombre == "Curl predicador en máquina"


def test_extension_de_cuadriceps_por_maquina_y_curl_nordico(cat):
    assert cat.exacto("Extensión de cuádriceps").nombre == "Extensión de cuádriceps en máquina"  # V11: nombre antiguo como alias
    assert cat.exacto("extension cuadriceps discos").material == "maquina_discos"
    assert cat.exacto("extension cuadriceps polea").material == "polea"
    assert cat.exacto("nordico").nombre == "Curl nórdico"
    assert cat.exacto("belt squat") is cat.exacto("maquina cinturon")
