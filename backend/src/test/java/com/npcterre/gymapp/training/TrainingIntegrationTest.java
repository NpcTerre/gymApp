package com.npcterre.gymapp.training;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import com.npcterre.gymapp.AsOwner;
import com.npcterre.gymapp.TestcontainersConfiguration;

/**
 * Objetivos, panel de volumen, récords y sugerencias de carga contra
 * PostgreSQL. Cada test usa un ejercicio que no tocan los demás.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AsOwner.class})
class TrainingIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @AfterEach
    void resetSettings() {
        jdbc.sql("DELETE FROM training_settings").update();
        jdbc.sql("DELETE FROM muscle_volume_target").update();
        jdbc.sql("DELETE FROM exercise_rep_range").update();
    }

    @Test
    void elObjetivoPorDefectoEsHipertrofiaYSePuedeCambiar() {
        assertThat(mvc.get().uri("/api/training/settings"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.goal", v -> v.assertThat().isEqualTo("hipertrofia"))
            .hasPathSatisfying("$.muscles.length()", v -> v.assertThat().isEqualTo(16))
            .hasPathSatisfying("$.muscles[0].minSets", v -> v.assertThat().isEqualTo(10));

        assertThat(mvc.put().uri("/api/training/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"goal\": \"fuerza\", \"carefulAreas\": [\"hombro\"]}"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.goal", v -> v.assertThat().isEqualTo("fuerza"))
            .hasPathSatisfying("$.carefulAreas[0]", v -> v.assertThat().isEqualTo("hombro"))
            .hasPathSatisfying("$.muscles[0].minSets", v -> v.assertThat().isEqualTo(6));

        assertThat(mvc.put().uri("/api/training/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"goal\": \"fuerza\", \"carefulAreas\": [\"oreja\"]}"))
            .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.put().uri("/api/training/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"goal\": \"volumen\"}"))
            .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void panelDeVolumenConObjetivoPersonalizadoPorMusculo() {
        saveSession(exerciseId("Hip thrust con barra"), Instant.now().minus(1, ChronoUnit.HOURS),
                "100", 10, 2, 3);

        assertThat(mvc.put().uri("/api/training/muscles/gluteo/target").contentType(MediaType.APPLICATION_JSON)
                .content("{\"minSets\": 12, \"maxSets\": 16}"))
            .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.put().uri("/api/training/muscles/gluteo/target").contentType(MediaType.APPLICATION_JSON)
                .content("{\"minSets\": 16, \"maxSets\": 12}"))
            .hasStatus(HttpStatus.BAD_REQUEST);

        assertThat(mvc.get().uri("/api/metrics/muscle-volume").param("weeks", "4"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.weeks.length()", v -> v.assertThat().isEqualTo(4))
            .hasPathSatisfying("$.muscles[?(@.muscleCode == 'gluteo')].minSets", v -> v.assertThat().asArray().containsExactly(12.0))
            .hasPathSatisfying("$.muscles[?(@.muscleCode == 'gluteo')].customTarget", v -> v.assertThat().asArray().containsExactly(true))
            .hasPathSatisfying("$.muscles[?(@.muscleCode == 'gluteo')].directSets[*]",
                    v -> v.assertThat().asArray().anySatisfy(n -> assertThat(((Number) n).doubleValue()).isGreaterThanOrEqualTo(3)));
    }

    @Test
    void sugiereSubirConDobleProgresionYRespetaElRangoPersonalizado() {
        long ex = exerciseId("Press banca en multipower");
        saveSession(ex, Instant.now().minus(3, ChronoUnit.DAYS), "60", 10, 2, 3);

        assertThat(mvc.get().uri("/api/training/load-suggestions/{id}", ex))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.action", v -> v.assertThat().isEqualTo("SUBIR"))
            .hasPathSatisfying("$.weightKg", v -> v.assertThat().asNumber().satisfies(n -> assertThat(n.doubleValue()).isEqualTo(62.5)))
            .hasPathSatisfying("$.repMin", v -> v.assertThat().isEqualTo(6))
            .hasPathSatisfying("$.repMax", v -> v.assertThat().isEqualTo(10));

        assertThat(mvc.put().uri("/api/training/exercises/{id}/rep-range", ex).contentType(MediaType.APPLICATION_JSON)
                .content("{\"repMin\": 8, \"repMax\": 12, \"incrementKg\": 5}"))
            .hasStatus(HttpStatus.NO_CONTENT);

        assertThat(mvc.get().uri("/api/training/load-suggestions/{id}", ex))
            .bodyJson()
            .hasPathSatisfying("$.action", v -> v.assertThat().isEqualTo("MANTENER"))
            .hasPathSatisfying("$.repsTarget", v -> v.assertThat().isEqualTo(11))
            .hasPathSatisfying("$.customRange", v -> v.assertThat().isEqualTo(true));

        assertThat(mvc.get().uri("/api/training/load-suggestions"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$[?(@.exerciseId == %d)].incrementKg".formatted(ex), v -> v.assertThat().asArray().containsExactly(5.0));
    }

    @Test
    void trasUnParonLargoPideRetomarConMenosPesoYMasMargenEnElHombro() {
        long ex = exerciseId("Press militar con barra");
        saveSession(ex, Instant.now().minus(660, ChronoUnit.DAYS), "50", 8, null, 3);

        assertThat(mvc.get().uri("/api/training/load-suggestions/{id}", ex))
            .bodyJson()
            .hasPathSatisfying("$.action", v -> v.assertThat().isEqualTo("RETOMAR"))
            .hasPathSatisfying("$.weightKg", v -> v.assertThat().asNumber().satisfies(n -> assertThat(n.doubleValue()).isEqualTo(30.0)))
            .hasPathSatisfying("$.rirMissing", v -> v.assertThat().isEqualTo(true));

        mvc.put().uri("/api/training/settings").contentType(MediaType.APPLICATION_JSON)
            .content("{\"goal\": \"hipertrofia\", \"carefulAreas\": [\"hombro\"]}").exchange();

        assertThat(mvc.get().uri("/api/training/load-suggestions/{id}", ex))
            .bodyJson()
            .hasPathSatisfying("$.weightKg", v -> v.assertThat().asNumber().satisfies(n -> assertThat(n.doubleValue()).isEqualTo(25.0)))
            .hasPathSatisfying("$.carefulArea", v -> v.assertThat().isEqualTo("hombro"));
    }

    @Test
    void recordsPorEjercicioYPorRepeticiones() {
        long ex = exerciseId("Sentadilla frontal");
        saveSession(ex, Instant.now().minus(10, ChronoUnit.DAYS), "60", 10, 2, 2);
        saveSession(ex, Instant.now().minus(3, ChronoUnit.DAYS), "70", 5, 1, 2);

        assertThat(mvc.get().uri("/api/metrics/records"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$[?(@.exerciseId == %d)].bestE1rmKg".formatted(ex), v -> v.assertThat().asArray().containsExactly(81.7))
            .hasPathSatisfying("$[?(@.exerciseId == %d)].maxWeightKg".formatted(ex), v -> v.assertThat().asArray().containsExactly(70.0))
            .hasPathSatisfying("$[?(@.exerciseId == %d)].sessions".formatted(ex), v -> v.assertThat().asArray().containsExactly(2));

        assertThat(mvc.get().uri("/api/metrics/records/{id}/reps", ex))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$[?(@.reps == 5)].weightKg", v -> v.assertThat().asArray().containsExactly(70.0))
            .hasPathSatisfying("$[?(@.reps == 8)].weightKg", v -> v.assertThat().asArray().containsExactly(60.0))
            .hasPathSatisfying("$[?(@.reps == 12)]", v -> v.assertThat().asArray().isEmpty());
    }

    @Test
    void elCalentamientoDelManguitoRotadorNoCuentaEnVolumenRecordsNiSugerencias() {
        long ex = exerciseId("Rotación externa en polea");
        saveSession(ex, Instant.now().minus(2, ChronoUnit.HOURS), "5", 15, 3, 3);

        assertThat(mvc.get().uri("/api/training/load-suggestions/{id}", ex)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.get().uri("/api/metrics/records"))
            .bodyJson()
            .hasPathSatisfying("$[?(@.exerciseId == %d)]".formatted(ex), v -> v.assertThat().asArray().isEmpty());
        // El manguito rotador no tiene objetivo de series: no sale en el panel
        assertThat(mvc.get().uri("/api/metrics/muscle-volume").param("weeks", "2"))
            .bodyJson()
            .hasPathSatisfying("$.muscles[?(@.muscleCode == 'manguito_rotador')]", v -> v.assertThat().asArray().isEmpty());
        assertThat(mvc.get().uri("/api/exercises/catalog"))
            .bodyJson()
            .hasPathSatisfying("$[?(@.exerciseId == %d)].warmup".formatted(ex), v -> v.assertThat().asArray().containsExactly(true));
        assertThat(mvc.get().uri("/api/exercises").param("q", "infraespinoso"))
            .bodyJson()
            .hasPathSatisfying("$[0].exerciseId", v -> v.assertThat().asNumber().satisfies(n -> assertThat(n.longValue()).isEqualTo(ex)));
    }

    @Test
    void alCambiarDeGimnasioPoleasYMaquinasEmpiezanDeCeroPeroLaBarraNo() {
        long polea = exerciseId("Jalón al pecho a una mano en polea");
        long barra = exerciseId("Curl de muñeca con barra");
        saveSession(polea, Instant.now().minus(5, ChronoUnit.DAYS), "40", 10, 2, 3);
        saveSession(barra, Instant.now().minus(5, ChronoUnit.DAYS), "30", 12, 2, 3);
        assertThat(mvc.get().uri("/api/training/load-suggestions/{id}", polea)).hasStatusOk();

        assertThat(mvc.put().uri("/api/training/gym").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Fitness Park Parquesur\"}"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.gyms[?(@.current == true)].name", v -> v.assertThat().asArray().containsExactly("Fitness Park Parquesur"));

        // La polea del gimnasio anterior ya no es referencia; la barra sí
        assertThat(mvc.get().uri("/api/training/load-suggestions/{id}", polea)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.get().uri("/api/training/load-suggestions/{id}", barra)).hasStatusOk();
        assertThat(mvc.get().uri("/api/metrics/records"))
            .bodyJson()
            .hasPathSatisfying("$[?(@.exerciseId == %d)]".formatted(polea), v -> v.assertThat().asArray().isEmpty());
        // ...pero el historial sigue ahí
        assertThat(mvc.get().uri("/api/metrics/progression/{id}", polea))
            .hasStatusOk();

        // Una sesión nueva se guarda en el gimnasio actual y vuelve a haber sugerencia
        saveSession(polea, Instant.now().minus(1, ChronoUnit.HOURS), "30", 10, 2, 3);
        assertThat(mvc.get().uri("/api/training/load-suggestions/{id}", polea))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.previousWeightKg", v -> v.assertThat().asNumber().satisfies(n -> assertThat(n.doubleValue()).isEqualTo(30.0)));

        // Con "desde", lo apuntado ese día o después pasa al gimnasio indicado (aquí, todo el test)
        String since = java.time.LocalDate.now().minusDays(10).toString();
        assertThat(mvc.put().uri("/api/training/gym").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"fitness park  parquesur\", \"since\": \"%s\"}".formatted(since)))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.gyms[?(@.name == 'Fitness Park Parquesur')]", v -> v.assertThat().asArray().hasSize(1));
        assertThat(mvc.get().uri("/api/training/load-suggestions/{id}", polea))
            .bodyJson()
            .hasPathSatisfying("$.previousWeightKg", v -> v.assertThat().asNumber().satisfies(n -> assertThat(n.doubleValue()).isEqualTo(30.0)));

        assertThat(mvc.put().uri("/api/training/gym").contentType(MediaType.APPLICATION_JSON).content("{\"name\": \" \"}"))
            .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void lasSeriesDeCalentamientoNoCuentanEnRecordsProgresionNiSugerencias() {
        long ex = exerciseId("Curl predicador en máquina de discos");
        UUID id = UUID.randomUUID();
        // Dos de calentamiento (una con más peso que las efectivas, para que se note si contara) y dos efectivas
        String body = """
                {"id": "%s", "label": "Tirón", "startedAt": "%s", "endedAt": "%s",
                 "exercises": [{"id": "%s", "exerciseId": %d, "sets": [
                   {"id": "%s", "setType": "calentamiento", "weightKg": 10, "reps": 15},
                   {"id": "%s", "setType": "calentamiento", "weightKg": 40, "reps": 12},
                   {"id": "%s", "setType": "efectiva", "weightKg": 30, "reps": 10, "rir": 2},
                   {"id": "%s", "setType": "efectiva", "weightKg": 30, "reps": 9, "rir": 1}
                 ]}]}
                """.formatted(id, Instant.now().minus(2, ChronoUnit.HOURS), Instant.now().minus(1, ChronoUnit.HOURS),
                UUID.randomUUID(), ex, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        assertThat(mvc.put().uri("/api/sessions/{id}", id).contentType(MediaType.APPLICATION_JSON).content(body))
            .hasStatusOk();

        assertThat(mvc.get().uri("/api/metrics/records"))
            .bodyJson()
            .hasPathSatisfying("$[?(@.exerciseId == %d)].maxWeightKg".formatted(ex), v -> v.assertThat().asArray().containsExactly(30.0))
            .hasPathSatisfying("$[?(@.exerciseId == %d)].bestVolumeKg".formatted(ex), v -> v.assertThat().asArray().containsExactly(570.0));
        assertThat(mvc.get().uri("/api/metrics/progression/{id}", ex))
            .bodyJson()
            .hasPathSatisfying("$[0].effectiveSets", v -> v.assertThat().asNumber().satisfies(n -> assertThat(n.intValue()).isEqualTo(2)))
            .hasPathSatisfying("$[0].totalReps", v -> v.assertThat().asNumber().satisfies(n -> assertThat(n.intValue()).isEqualTo(19)));
        assertThat(mvc.get().uri("/api/training/load-suggestions/{id}", ex))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.previousWeightKg", v -> v.assertThat().asNumber().satisfies(n -> assertThat(n.doubleValue()).isEqualTo(30.0)));
        // Bíceps: 2 series en la semana, no 4
        assertThat(mvc.get().uri("/api/metrics/muscle-volume").param("weeks", "1"))
            .bodyJson()
            .hasPathSatisfying("$.muscles[?(@.muscleCode == 'biceps')].effectiveSets[0]",
                v -> v.assertThat().asArray().singleElement().satisfies(n -> assertThat(((Number) n).doubleValue()).isEqualTo(2.0)));
    }

    @Test
    void jalonAlPechoConAgarreProNeutroYSupino() {
        long prono = exerciseId("Jalón al pecho agarre prono");
        assertThat(exerciseId("Jalón al pecho agarre neutro")).isNotEqualTo(prono);
        assertThat(exerciseId("Jalón al pecho agarre supino")).isNotEqualTo(prono);
        // El nombre antiguo sigue llevando al de agarre prono
        assertThat(mvc.get().uri("/api/exercises").param("q", "jalón al pecho"))
            .bodyJson()
            .hasPathSatisfying("$[0].name", v -> v.assertThat().isEqualTo("Jalón al pecho agarre prono"));
        assertThat(mvc.get().uri("/api/exercises").param("q", "jalon supino"))
            .bodyJson()
            .hasPathSatisfying("$[0].name", v -> v.assertThat().isEqualTo("Jalón al pecho agarre supino"));
        assertThat(mvc.get().uri("/api/exercises").param("q", "jalon neutro"))
            .bodyJson()
            .hasPathSatisfying("$[0].name", v -> v.assertThat().isEqualTo("Jalón al pecho agarre neutro"));
    }

    @Test
    void enElCurlNordicoMenosPesoEsMejorMarca() {
        long ex = exerciseId("Curl nórdico");
        saveSession(ex, Instant.now().minus(10, ChronoUnit.DAYS), "30", 12, 2, 2);
        saveSession(ex, Instant.now().minus(3, ChronoUnit.DAYS), "20", 12, 2, 2);

        assertThat(mvc.get().uri("/api/exercises/catalog"))
            .bodyJson()
            .hasPathSatisfying("$[?(@.exerciseId == %d)].loadType".formatted(ex), v -> v.assertThat().asArray().containsExactly("corporal_asistida"));
        assertThat(mvc.get().uri("/api/metrics/records"))
            .bodyJson()
            .hasPathSatisfying("$[?(@.exerciseId == %d)].maxWeightKg".formatted(ex), v -> v.assertThat().asArray().containsExactly(20.0));
        assertThat(mvc.get().uri("/api/metrics/records/{id}/reps", ex))
            .bodyJson()
            .hasPathSatisfying("$[?(@.reps == 10)].weightKg", v -> v.assertThat().asArray().containsExactly(20.0));
        assertThat(mvc.get().uri("/api/training/load-suggestions/{id}", ex))
            .bodyJson()
            .hasPathSatisfying("$.action", v -> v.assertThat().isEqualTo("SUBIR"))
            .hasPathSatisfying("$.weightKg", v -> v.assertThat().asNumber().satisfies(n -> assertThat(n.doubleValue()).isEqualTo(15.0)));

        // Con dos asistencias en la misma sesión, la gráfica se queda con la menor
        UUID id = UUID.randomUUID();
        String body = """
                {"id": "%s", "label": "Pierna", "startedAt": "%s",
                 "exercises": [{"id": "%s", "exerciseId": %d, "sets": [
                   {"id": "%s", "setType": "efectiva", "weightKg": 25, "reps": 8},
                   {"id": "%s", "setType": "efectiva", "weightKg": 15, "reps": 6}
                 ]}]}
                """.formatted(id, Instant.now().minus(1, ChronoUnit.HOURS), UUID.randomUUID(), ex, UUID.randomUUID(), UUID.randomUUID());
        assertThat(mvc.put().uri("/api/sessions/{id}", id).contentType(MediaType.APPLICATION_JSON).content(body)).hasStatusOk();
        assertThat(mvc.get().uri("/api/metrics/progression/{id}", ex))
            .bodyJson()
            .hasPathSatisfying("$[*].topWeightKg", v -> v.assertThat().asArray().containsExactly(30.0, 20.0, 15.0));
    }

    @Test
    void extensionDeCuadricepsSeparadaPorMaquinaYSentadillaConCinturonFacilDeEncontrar() {
        assertFirstMatch("extensión de cuádriceps", "Extensión de cuádriceps en máquina");
        assertFirstMatch("extension cuadriceps discos", "Extensión de cuádriceps en máquina de discos");
        assertFirstMatch("extension cuadriceps polea", "Extensión de cuádriceps en polea");
        assertFirstMatch("maquina cinturon", "Sentadilla con cinturón");
        assertFirstMatch("nordico", "Curl nórdico");
    }

    private void assertFirstMatch(String query, String expected) {
        assertThat(mvc.get().uri("/api/exercises").param("q", query))
            .bodyJson()
            .hasPathSatisfying("$[0].name", v -> v.assertThat().isEqualTo(expected));
    }

    private void saveSession(long exerciseId, Instant startedAt, String weight, int reps, Integer rir, int sets) {
        UUID id = UUID.randomUUID();
        StringBuilder setsJson = new StringBuilder();
        for (int i = 0; i < sets; i++) {
            if (i > 0) setsJson.append(',');
            setsJson.append("""
                    {"id": "%s", "setType": "efectiva", "weightKg": %s, "reps": %d, "rir": %s}
                    """.formatted(UUID.randomUUID(), weight, reps, rir == null ? "null" : rir));
        }
        String body = """
                {"id": "%s", "label": "Test", "startedAt": "%s",
                 "exercises": [{"id": "%s", "exerciseId": %d, "sets": [%s]}]}
                """.formatted(id, startedAt, UUID.randomUUID(), exerciseId, setsJson);
        assertThat(mvc.put().uri("/api/sessions/{id}", id).contentType(MediaType.APPLICATION_JSON).content(body))
            .hasStatusOk();
    }

    private long exerciseId(String name) {
        return jdbc.sql("SELECT id FROM exercise WHERE name = :n").param("n", name).query(Long.class).single();
    }
}
