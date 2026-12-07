import json
import threading
from datetime import date, time
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs, urlparse
from zoneinfo import ZoneInfo

import pytest

from gymimport import catalog, loader, mapping, notes

MADRID = ZoneInfo("Europe/Madrid")


@pytest.fixture(scope="module")
def cat():
    return catalog.cargar_sql()


def preparar(cat, texto, decisiones_usuario=None):
    sesiones = notes.leer_texto(texto).sesiones
    filas = mapping.construir(sesiones, cat)
    for f in filas:
        f.ejercicio = (decisiones_usuario or {}).get(f.texto, f.ejercicio)
    decisiones, errores = mapping.decisiones(filas, cat)
    assert errores == []
    ids = {e.nombre: i for i, e in enumerate(cat.ejercicios, start=1)}
    return sesiones, filas, decisiones, cat, ids


NOTAS = """12/09/2023 Pecho
Press Plano Libre c20-10 40-10 r2/50-8
pres banca 45-8
abs bici 20/20
"""


def test_construye_el_cuerpo_del_put(cat):
    plan = loader.planificar(*preparar(cat, NOTAS, {"pres banca": "ok", "abs bici": "ignorar"}),
                             time(19, 0), MADRID)
    [s] = plan.sesiones
    assert s["label"] == "Pecho"
    assert s["startedAt"] == "2023-09-12T17:00:00Z"  # 19:00 en Madrid (verano)
    assert [len(e["sets"]) for e in s["exercises"]] == [3, 1]
    primera = s["exercises"][0]["sets"][0]
    assert (primera["setType"], primera["weightKg"], primera["reps"], primera["rir"]) == ("calentamiento", 20.0, 10, None)
    assert s["exercises"][0]["sets"][1]["rir"] == 2.0
    assert plan.ignorados == 1
    assert plan.alias == [("pres banca", "Press banca con barra")]  # sólo los asignados a mano
    assert plan.series == 4


def test_ids_deterministas(cat):
    args = preparar(cat, NOTAS, {"pres banca": "ok", "abs bici": "ignorar"})
    a = loader.planificar(*args, time(19, 0), MADRID)
    b = loader.planificar(*args, time(19, 0), MADRID)
    assert a.sesiones == b.sesiones
    assert a.sesiones[0]["id"] == str(loader.id_sesion(date(2023, 9, 12)))


def test_pendientes_no_se_cargan(cat):
    plan = loader.planificar(*preparar(cat, NOTAS), time(19, 0), MADRID)
    assert plan.pendientes == {"pres banca": 1, "abs bici": 1}
    assert len(plan.sesiones[0]["exercises"]) == 1


def test_respeta_los_limites_del_backend(cat):
    plan = loader.planificar(*preparar(cat, "1/1/2024\nPress banca 1200-1/60-8 r12\n"), time(19, 0), MADRID)
    [serie] = plan.sesiones[0]["exercises"][0]["sets"]
    assert (serie["weightKg"], serie["rir"]) == (60.0, None)
    assert len(plan.avisos) == 2


class _FakeBackend(BaseHTTPRequestHandler):
    """Imita el login y las tres rutas de la API que usa el importador."""
    ejercicios = {"Press banca con barra": 1, "Jalón al pecho": 7}
    peticiones: list = []
    TOKEN = "token-de-prueba"

    def _autorizado(self):
        if self.headers.get("Authorization") == f"Bearer {self.TOKEN}":
            return True
        self._json(401)
        return False

    def _json(self, codigo, cuerpo=None):
        datos = b"" if cuerpo is None else json.dumps(cuerpo).encode()
        self.send_response(codigo)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(datos)))
        self.end_headers()
        self.wfile.write(datos)

    def _cuerpo(self):
        return json.loads(self.rfile.read(int(self.headers["Content-Length"])))

    def do_GET(self):
        if not self._autorizado():
            return
        if urlparse(self.path).path == "/api/sessions":
            return self._json(200, list(self.sesiones.values()))
        q = parse_qs(urlparse(self.path).query)["q"][0]
        i = self.ejercicios.get(q)
        self._json(200, [] if i is None else [{"exerciseId": i, "name": q, "score": 1.0}])

    def do_POST(self):
        if self.path == "/api/auth/login":
            cuerpo = self._cuerpo()
            if cuerpo != {"username": "daniel", "password": "secreta"}:
                return self._json(401, {"message": "Usuario o contraseña incorrectos"})
            self.send_response(200)
            self.send_header("Set-Cookie", f"{loader.COOKIE_SESION}={self.TOKEN}; Path=/api; HttpOnly; SameSite=Strict")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        if not self._autorizado():
            return
        self.peticiones.append(("POST", self.path, self._cuerpo()))
        self._json(204)

    def do_PUT(self):
        if not self._autorizado():
            return
        cuerpo = self._cuerpo()
        self.peticiones.append(("PUT", self.path, cuerpo))
        self._json(200, cuerpo)

    def do_DELETE(self):
        if not self._autorizado():
            return
        self.peticiones.append(("DELETE", self.path, None))
        self.sesiones.pop(self.path.rsplit("/", 1)[1], None)
        self._json(204)

    def log_message(self, *args):
        pass


@pytest.fixture
def backend():
    _FakeBackend.peticiones = []
    _FakeBackend.sesiones = {}
    servidor = HTTPServer(("127.0.0.1", 0), _FakeBackend)
    hilo = threading.Thread(target=servidor.serve_forever, daemon=True)
    hilo.start()
    yield f"http://127.0.0.1:{servidor.server_port}"
    servidor.shutdown()


def test_cliente_http(backend):
    api = loader.ApiHttp(backend)
    with pytest.raises(loader.ErrorLogin, match="iniciar sesión"):
        loader.resolver_ids(api, {"Press banca con barra"})
    with pytest.raises(loader.ErrorLogin, match="incorrectos"):
        api.entrar("daniel", "otra")

    api.entrar("daniel", "secreta")
    ids, faltan = loader.resolver_ids(api, {"Press banca con barra", "Remo con barra"})
    assert ids == {"Press banca con barra": 1}
    assert faltan == ["Remo con barra"]

    plan = loader.Plan(sesiones=[{"id": "abc", "exercises": []}], alias=[("pres banca", "Press banca con barra")])
    loader.ejecutar(api, plan, ids)
    assert _FakeBackend.peticiones == [
        ("POST", "/api/exercises/1/aliases", {"alias": "pres banca"}),
        ("PUT", "/api/sessions/abc", {"id": "abc", "exercises": []}),
    ]


def test_mismo_mote_en_dos_rutinas(cat):
    texto = "# Empuje\n1/2/2024\nMulti 0/20/40-8\nUni 25-10\n# Hombro\n2/2/2024\nMulti 0/20/30-8\nUni 20-10\n"
    sesiones = notes.leer_texto(texto).sesiones
    filas = mapping.construir(sesiones, cat)
    assert sorted((f.rutina, f.texto) for f in filas) == [
        ("Empuje", "multi"), ("Empuje", "uni"), ("Hombro", "multi"), ("Hombro", "uni")]
    elegido = {("Empuje", "multi"): "Press banca en multipower", ("Hombro", "multi"): "Press militar en multipower",
               ("Empuje", "uni"): "Extensión de tríceps en polea", ("Hombro", "uni"): "Extensión de tríceps en polea"}
    for f in filas:
        f.ejercicio = elegido[(f.rutina, f.texto)]
    decisiones, _ = mapping.decisiones(filas, cat)
    ids = {e.nombre: i for i, e in enumerate(cat.ejercicios, start=1)}
    plan = loader.planificar(sesiones, filas, decisiones, cat, ids, time(19, 0), MADRID)

    ejercicio = {s["label"]: s["exercises"][0]["exerciseId"] for s in plan.sesiones}
    assert ejercicio == {"Empuje": ids["Press banca en multipower"], "Hombro": ids["Press militar en multipower"]}
    # "multi" es ambiguo: no se aprende como alias. "uni" significa lo mismo en las dos: sí.
    assert plan.alias == [("uni", "Extensión de tríceps en polea")]
    assert plan.sesiones[0]["id"] != str(loader.id_sesion(date(2024, 2, 1)))  # el id incluye la rutina


def test_solo_se_consideran_importadas_las_del_importador(cat):
    plan = loader.planificar(*preparar(cat, NOTAS, {"pres banca": "ok", "abs bici": "ignorar"}), time(19, 0), MADRID)
    [importada] = plan.sesiones
    assert loader.es_importada(importada)
    import uuid as _uuid
    desde_app = dict(importada, id=str(_uuid.uuid4()))            # la PWA genera UUID v4
    assert not loader.es_importada(desde_app)
    copiada_a_mano = dict(importada, notes="Pecho, buen día")       # v5 pero sin la marca
    assert not loader.es_importada(copiada_a_mano)
    assert not loader.es_importada({"id": "no-es-uuid", "notes": loader.MARCA_IMPORTADA})


def test_deshacer_borra_solo_lo_importado(cat, backend, monkeypatch, capsys):
    from gymimport.cli import main
    import uuid as _uuid
    plan = loader.planificar(*preparar(cat, NOTAS, {"pres banca": "ok", "abs bici": "ignorar"}), time(19, 0), MADRID)
    [importada] = plan.sesiones
    de_la_app = {"id": str(_uuid.uuid4()), "startedAt": "2026-12-01T18:00:00Z", "notes": None, "exercises": []}
    _FakeBackend.sesiones = {importada["id"]: importada, de_la_app["id"]: de_la_app}
    monkeypatch.setenv("GYMAPP_CONTRASENA", "secreta")

    monkeypatch.setattr("builtins.input", lambda _: "no")
    assert main(["deshacer", "--api", backend, "--usuario", "daniel"]) == 1
    assert len(_FakeBackend.sesiones) == 2

    assert main(["deshacer", "--api", backend, "--usuario", "daniel", "--si"]) == 0
    assert list(_FakeBackend.sesiones) == [de_la_app["id"]]
    assert "Se conservan las otras 1" in capsys.readouterr().out
