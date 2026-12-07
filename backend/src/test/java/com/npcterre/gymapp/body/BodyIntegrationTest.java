package com.npcterre.gymapp.body;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.npcterre.gymapp.AsOwner;
import com.npcterre.gymapp.TestcontainersConfiguration;

/** Medidas corporales contra PostgreSQL: upsert por día, ajustes, validación y fuerza relativa. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AsOwner.class})
class BodyIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    BodyService body;

    @Test
    void measurementIsUpsertedByDayAndIdempotent() {
        String day = LocalDate.now().minusDays(40).toString();

        assertThat(put(day, "{\"weightKg\": 76.4, \"waistCm\": 82}")).hasStatusOk();
        // reenviarlo (cola offline) no duplica
        assertThat(put(day, "{\"weightKg\": 76.4, \"waistCm\": 82}")).hasStatusOk();
        // corregirlo sustituye la fila completa: la cintura deja de estar
        assertThat(put(day, "{\"weightKg\": 76.1, \"armCm\": 36.5, \"notes\": \" en ayunas \"}"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.measuredOn", v -> v.assertThat().isEqualTo(day));

        assertThat(jdbc.sql("SELECT count(*) FROM body_measurement WHERE measured_on = :d::date")
                .param("d", day).query(Integer.class).single()).isEqualTo(1);

        assertThat(mvc.get().uri("/api/body/measurements").param("days", "60"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$[?(@.measuredOn == '" + day + "')].weightKg",
                    v -> v.assertThat().asArray().containsExactly(76.1))
            .hasPathSatisfying("$[?(@.measuredOn == '" + day + "')].waistCm",
                    v -> v.assertThat().asArray().containsExactly((Object) null))
            .hasPathSatisfying("$[?(@.measuredOn == '" + day + "')].notes",
                    v -> v.assertThat().asArray().containsExactly("en ayunas"));

        assertThat(mvc.delete().uri("/api/body/measurements/{d}", day)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(jdbc.sql("SELECT count(*) FROM body_measurement WHERE measured_on = :d::date")
                .param("d", day).query(Integer.class).single()).isZero();
    }

    @Test
    void rejectsTyposEmptyEntriesAndFutureDates() {
        String day = LocalDate.now().minusDays(41).toString();
        assertThat(put(day, "{\"weightKg\": 764}")).hasStatus(HttpStatus.BAD_REQUEST);    // 76,4 mal escrito
        assertThat(put(day, "{\"armCm\": 3.6}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(put(day, "{\"notes\": \"sólo una nota\"}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(put(LocalDate.now().plusDays(5).toString(), "{\"weightKg\": 76}"))
            .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void settingsHaveDefaultsAndCanBeChanged() {
        UUID user = newUser();
        assertThat(body.settings(user)).isEqualTo(BodySettingsDto.DEFAULTS);

        BodySettingsDto saved = body.saveSettings(user,
                new BodySettingsDto(List.of("weightKg", "calfCm", "weightKg", "neckCm"), 3, 28));
        assertThat(saved.fields()).containsExactly("weightKg", "calfCm", "neckCm");
        assertThat(body.settings(user)).isEqualTo(saved);

        assertThat(mvc.put().uri("/api/body/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fields\": [\"weightKg\", \"bicepsIzquierdo\"], \"weighEveryDays\": 7, \"measureEveryDays\": 14}"))
            .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.put().uri("/api/body/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fields\": [\"weightKg\"], \"weighEveryDays\": 0, \"measureEveryDays\": 14}"))
            .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.put().uri("/api/body/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fields\": [\"weightKg\", \"waistCm\"], \"weighEveryDays\": 7, \"measureEveryDays\": 21}"))
            .hasStatusOk();
        assertThat(mvc.get().uri("/api/body/settings"))
            .bodyJson()
            .hasPathSatisfying("$.measureEveryDays", v -> v.assertThat().isEqualTo(21));
    }

    @Test
    void relativeStrengthDividesWeeklyBestByBodyWeight() {
        UUID user = newUser();
        long squat = jdbc.sql("SELECT id FROM exercise WHERE name = 'Sentadilla con barra' AND owner_id IS NULL")
            .query(Long.class).single();
        LocalDate thisMonday = LocalDate.now(ZoneId.of("Europe/Madrid")).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate lastMonday = thisMonday.minusWeeks(1);

        // semana pasada: dos pesajes (media 80) y sentadilla 100 × 5 -> 1RM est. 116,7
        weigh(user, lastMonday, "79.5");
        weigh(user, lastMonday.plusDays(2), "80.5");
        session(user, squat, lastMonday.plusDays(1), "100", 5);
        // esta semana: sin pesaje (se usa el último, 80,5) y 105 × 5 -> 122,5
        session(user, squat, thisMonday, "105", 5);

        List<RelativeStrengthPoint> points = body.relativeStrength(user, thisMonday.minusWeeks(4), 4);
        assertThat(points).extracting(RelativeStrengthPoint::weekStart).containsExactly(lastMonday, thisMonday);
        assertThat(points.getFirst().bodyWeightKg()).isEqualByComparingTo("80");
        assertThat(points.getFirst().ratio()).isEqualByComparingTo("1.46");
        assertThat(points.getLast().bodyWeightKg()).isEqualByComparingTo("80.5");
        assertThat(points.getLast().ratio()).isEqualByComparingTo("1.52");
    }

    private MvcTestResult put(String day, String json) {
        return mvc.put().uri("/api/body/measurements/{d}", day).contentType(MediaType.APPLICATION_JSON)
            .content(json).exchange();
    }

    private UUID newUser() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_user (id, email, display_name) VALUES (:id, :email, 'Test')")
            .param("id", id).param("email", id + "@test.local").update();
        return id;
    }

    private void weigh(UUID user, LocalDate day, String kg) {
        jdbc.sql("INSERT INTO body_measurement (user_id, measured_on, weight_kg) VALUES (:u, :d, :kg)")
            .param("u", user).param("d", day).param("kg", new BigDecimal(kg)).update();
    }

    private void session(UUID user, long exerciseId, LocalDate day, String kg, int reps) {
        UUID session = UUID.randomUUID();
        UUID entry = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO workout_session (id, user_id, started_at)
                VALUES (:id, :u, (:d::date + time '18:00') AT TIME ZONE 'Europe/Madrid')""")
            .param("id", session).param("u", user).param("d", day).update();
        jdbc.sql("INSERT INTO session_exercise (id, session_id, exercise_id, position) VALUES (:id, :s, :e, 0)")
            .param("id", entry).param("s", session).param("e", exerciseId).update();
        jdbc.sql("""
                INSERT INTO exercise_set (id, session_exercise_id, position, set_type, weight_kg, reps, rir)
                VALUES (gen_random_uuid(), :se, 0, 'efectiva', :kg, :reps, 2)""")
            .param("se", entry).param("kg", new BigDecimal(kg)).param("reps", reps).update();
    }
}
