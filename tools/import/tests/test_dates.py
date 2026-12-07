from datetime import date

import pytest

from gymimport import dates
from gymimport.dates import Cabecera


@pytest.mark.parametrize("linea, esperado", [
    ("12/03/2023", Cabecera(12, 3, 2023, None)),
    ("12-03-23", Cabecera(12, 3, 2023, None)),
    ("12.3.2023", Cabecera(12, 3, 2023, None)),
    ("2023-03-12", Cabecera(12, 3, 2023, None)),
    ("12/3", Cabecera(12, 3, None, None)),
    ("12/3 Pecho y tríceps", Cabecera(12, 3, None, "Pecho y tríceps")),
    ("Lunes 12/3", Cabecera(12, 3, None, None)),
    ("miércoles, 12 de marzo de 2023", Cabecera(12, 3, 2023, None)),
    ("12 marzo 2023 - Pierna", Cabecera(12, 3, 2023, "Pierna")),
    ("5 oct", Cabecera(5, 10, None, None)),
    ("12 sept. 23", Cabecera(12, 9, 2023, None)),
    ("--- 12/03/2023 Empuje ---", Cabecera(12, 3, 2023, "Empuje")),
    ("12/3 press banca 60-8", Cabecera(12, 3, None, "press banca 60-8")),   # fecha + ejercicio
    ("19 septiembre (sesión corta, me salté el 17)", Cabecera(19, 9, None, "(sesión corta, me salté el 17)")),
    ("7 noviembre )", Cabecera(7, 11, None, None)),
    ("14 tarde octubre", Cabecera(14, 10, None, None)),                      # palabra de relleno
    ("Pierna B 8 diciembre", Cabecera(8, 12, None, None, "Pierna B")),
    ("Otro gimnasio 30 octubre", Cabecera(30, 10, None, None, "Otro gimnasio")),
])
def test_reconoce_cabeceras(linea, esperado):
    assert dates.detectar(linea) == esperado


@pytest.mark.parametrize("linea", [
    "Dominadas 10/8/7",
    "10/8/7",            # repeticiones, no fecha
    "60-8",              # 60 kg x 8: con guion hace falta el año
    "60-8/60-8",
    "40/10",             # día imposible
    "12/13",             # mes imposible
    "Press plano libre 40-10/50-8",
    "10/8 9",            # tras la "fecha" viene otro número: son repeticiones
    "Pecho",
    "Gemelo prensa 120/200-9",
    "Plancha 1 minuto dos series",
    "Fui a otro gimnasio el sábado",
])
def test_no_confunde_series_con_fechas(linea):
    assert dates.detectar(linea) is None


def test_anio_explicito():
    assert dates.resolver(Cabecera(1, 2, 2024, None), 2020, 5) == (date(2024, 2, 1), False)


def test_anio_deducido_y_cambio_de_anio():
    assert dates.resolver(Cabecera(20, 11, None, None), 2023, 10) == (date(2023, 11, 20), True)
    assert dates.resolver(Cabecera(8, 1, None, None), 2023, 12) == (date(2024, 1, 8), True)
    # notas con lo más nuevo arriba: de enero a diciembre se retrocede
    assert dates.resolver(Cabecera(28, 12, None, None), 2024, 1) == (date(2023, 12, 28), True)


def test_sin_anio_conocido_falla():
    with pytest.raises(ValueError):
        dates.resolver(Cabecera(1, 2, None, None), None, None)
