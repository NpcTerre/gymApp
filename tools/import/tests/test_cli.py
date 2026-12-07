"""De principio a fin con el fichero de ejemplo ficticio."""
import csv
import json
from pathlib import Path

from gymimport.cli import main

EJEMPLO = Path(__file__).resolve().parents[1] / "ejemplos" / "notas_ficticias.txt"


def _decidir(ruta: Path, valores: dict[str, str]) -> None:
    with open(ruta, encoding="utf-8-sig", newline="") as f:
        filas = list(csv.DictReader(f, delimiter=";"))
    for fila in filas:
        if not fila["ejercicio"]:
            fila["ejercicio"] = valores.get(fila["texto"], "ok")
    with open(ruta, "w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=filas[0].keys(), delimiter=";")
        w.writeheader()
        w.writerows(filas)


def test_analizar_asignar_y_simular_carga(tmp_path, capsys):
    assert main(["analizar", str(EJEMPLO), "--salida", str(tmp_path)]) == 0
    informe = (tmp_path / "informe.md").read_text(encoding="utf-8")
    assert "**7 sesiones**" in informe
    assert "Nombres pendientes" in informe

    # Con nombres pendientes no se carga nada
    assert main(["cargar", "--salida", str(tmp_path), "--simular"]) == 1
    assert "sin asignar" in capsys.readouterr().err

    _decidir(tmp_path / "nombres.csv", {"abs bici": "ignorar"})
    assert main(["analizar", str(EJEMPLO), "--salida", str(tmp_path)]) == 0
    assert "Todo asignado" in capsys.readouterr().out

    assert main(["cargar", "--salida", str(tmp_path), "--simular"]) == 0
    carga = json.loads((tmp_path / "carga.json").read_text(encoding="utf-8"))
    assert len(carga["sesiones"]) == 7
    assert ["pres banca", "Press banca con barra"] in carga["alias"]
    etiquetas = [s["label"] for s in carga["sesiones"]]
    assert etiquetas[:3] == ["Pecho y tríceps", "Espalda", "Pierna"]


def test_cargar_sin_analizar(tmp_path, capsys):
    assert main(["cargar", "--salida", str(tmp_path), "--simular"]) == 2
