package com.npcterre.gymapp.training;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.npcterre.gymapp.training.LoadProgression.Action;
import com.npcterre.gymapp.training.LoadProgression.Confidence;
import com.npcterre.gymapp.training.LoadProgression.Params;
import com.npcterre.gymapp.training.LoadProgression.Performance;
import com.npcterre.gymapp.training.LoadProgression.Suggestion;
import com.npcterre.gymapp.training.LoadProgression.WorkSet;
import com.npcterre.gymapp.training.TrainingGoal.RepRange;

class LoadProgressionTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 7);
    static final Params BENCH = new Params(new RepRange(6, 10), new BigDecimal("2.5"), "externa", null);

    @Nested
    class DobleProgresion {

        @Test
        void subeCuandoTodasLasSeriesLleganArribaConRirDosOMas() {
            Suggestion s = suggest(BENCH, day(3, "60x10r2", "60x10r2", "60x10r3"));
            assertThat(s.action()).isEqualTo(Action.SUBIR);
            assertThat(s.weightKg()).isEqualByComparingTo("62.5");
            assertThat(s.repsTarget()).isEqualTo(6);
            assertThat(s.confidence()).isEqualTo(Confidence.ALTA);
        }

        @Test
        void mantieneSiLlegaArribaPeroConRirMenorQueDos() {
            Suggestion s = suggest(BENCH, day(3, "60x10r2", "60x10r1", "60x10r0"));
            assertThat(s.action()).isEqualTo(Action.MANTENER);
            assertThat(s.weightKg()).isEqualByComparingTo("60");
        }

        @Test
        void dentroDelRangoPideUnaRepeticionMas() {
            Suggestion s = suggest(BENCH, day(3, "60x9r2", "60x8r2", "60x8r1"));
            assertThat(s.action()).isEqualTo(Action.MANTENER);
            assertThat(s.repsTarget()).isEqualTo(9);
        }

        @Test
        void sinRirAplicaLaDobleProgresionClasicaConConfianzaMedia() {
            Suggestion s = suggest(BENCH, day(3, "60x10", "60x10", "60x11"));
            assertThat(s.action()).isEqualTo(Action.SUBIR);
            assertThat(s.rirMissing()).isTrue();
            assertThat(s.confidence()).isEqualTo(Confidence.MEDIA);
            assertThat(s.reason()).contains("Sin RIR");
        }

        @Test
        void conRirParcialMandaElRirConocido() {
            assertThat(suggest(BENCH, day(3, "60x10r1", "60x10", "60x10")).action()).isEqualTo(Action.MANTENER);
            assertThat(suggest(BENCH, day(3, "60x10r2", "60x10", "60x10")).action()).isEqualTo(Action.SUBIR);
        }

        @Test
        void laPiramideSeDecidePorLaSerieMasPesadaYIgnoraCalentamientos() {
            // 40-10 / 50-10 / 45-8: decide la de 50 kg
            Suggestion s = suggest(BENCH, day(3, "c20x15", "40x10", "50x10r2", "45x8"));
            assertThat(s.previousWeightKg()).isEqualByComparingTo("50");
            assertThat(s.action()).isEqualTo(Action.SUBIR);
        }

        @Test
        void conLastreSeSumaLastreYEnLaAsistidaSeQuitaAsistencia() {
            Params pullup = new Params(new RepRange(6, 10), new BigDecimal("2.5"), "corporal_lastre", null);
            assertThat(suggest(pullup, day(2, "0x10r2", "0x10r2")).weightKg()).isEqualByComparingTo("2.5");

            Params assisted = new Params(new RepRange(6, 10), new BigDecimal("5"), "corporal_asistida", null);
            Suggestion s = suggest(assisted, day(2, "20x10r2", "20x10r3"));
            assertThat(s.action()).isEqualTo(Action.SUBIR);
            assertThat(s.weightKg()).isEqualByComparingTo("15");
            assertThat(s.reason()).contains("baja la asistencia a 15 kg").doesNotContain("sube");
        }

        @Test
        void sinAsistenciaYaNoHayKilosQueQuitarSeSumanRepeticiones() {
            Params assisted = new Params(new RepRange(6, 10), new BigDecimal("5"), "corporal_asistida", null);
            Suggestion s = suggest(assisted, day(2, "0x10r2", "0x10r3"));
            assertThat(s.action()).isEqualTo(Action.MANTENER);
            assertThat(s.weightKg()).isEqualByComparingTo("0");
            assertThat(s.repsTarget()).isEqualTo(11);
        }

        @Test
        void enLaAsistidaNoLlegarAlRangoDosVecesSubeLaAsistencia() {
            Params assisted = new Params(new RepRange(6, 10), new BigDecimal("5"), "corporal_asistida", null);
            Suggestion s = suggest(assisted, day(10, "20x5r0"), day(3, "20x4r0"));
            assertThat(s.action()).isEqualTo(Action.BAJAR);
            assertThat(s.weightKg()).isEqualByComparingTo("25");
            assertThat(s.reason()).contains("Sube la asistencia a 25 kg");
        }
    }

    @Nested
    class Bajar {

        @Test
        void unaSesionPorDebajoDelRangoRepiteElPeso() {
            Suggestion s = suggest(BENCH, day(10, "60x8r2", "60x8r2"), day(3, "60x6r1", "60x5r0"));
            assertThat(s.action()).isEqualTo(Action.MANTENER);
            assertThat(s.weightKg()).isEqualByComparingTo("60");
        }

        @Test
        void dosSesionesSeguidasPorDebajoDelRangoBajanUnEscalon() {
            Suggestion s = suggest(BENCH, day(10, "60x5r0", "60x5r0"), day(3, "60x5r0", "60x4r0"));
            assertThat(s.action()).isEqualTo(Action.BAJAR);
            assertThat(s.weightKg()).isEqualByComparingTo("57.5");
        }

        @Test
        void caidaDeRendimientoSostenidaDescargaUnDiezPorCiento() {
            Suggestion s = suggest(BENCH,
                    day(20, "80x8r2"), day(17, "80x8r2"), day(14, "80x9r2"),
                    day(10, "75x7r1"), day(3, "75x6r1"));
            assertThat(s.action()).isEqualTo(Action.BAJAR);
            assertThat(s.weightKg()).isEqualByComparingTo("67.5");
            assertThat(s.reason()).contains("1RM estimado");
        }

        @Test
        void unaSolaSesionMalaNoEsCaidaDeRendimiento() {
            Suggestion s = suggest(BENCH, day(14, "80x8r2"), day(10, "80x8r2"), day(3, "75x7r1"));
            assertThat(s.action()).isNotEqualTo(Action.BAJAR);
        }
    }

    @Nested
    class VueltaTrasUnParon {

        @Test
        void tresSemanasNoEsUnParon() {
            assertThat(suggest(BENCH, day(21, "60x8r2")).action()).isEqualTo(Action.MANTENER);
        }

        @Test
        void porcentajeSegunLoLargoQueHaSidoElParon() {
            assertThat(suggest(BENCH, day(40, "100x8")).weightKg()).isEqualByComparingTo("90");
            assertThat(suggest(BENCH, day(120, "100x8")).weightKg()).isEqualByComparingTo("80");
            Suggestion longBreak = suggest(BENCH, day(660, "100x8"));
            assertThat(longBreak.action()).isEqualTo(Action.RETOMAR);
            assertThat(longBreak.weightKg()).isEqualByComparingTo("60");
            assertThat(longBreak.confidence()).isEqualTo(Confidence.BAJA);
            assertThat(longBreak.reason()).contains("22 meses");
        }

        @Test
        void zonaDelicadaEmpiezaAunMasSuave() {
            Params careful = new Params(BENCH.range(), BENCH.incrementKg(), "externa", "hombro");
            Suggestion s = suggest(careful, day(660, "100x8"));
            assertThat(s.weightKg()).isEqualByComparingTo("50");
            assertThat(s.reason()).contains("hombro").contains("dolor");
        }

        @Test
        void redondeaHaciaAbajoAlIncrementoDelMaterial() {
            Params dumbbells = new Params(new RepRange(6, 10), new BigDecimal("2"), "externa", null);
            assertThat(suggest(dumbbells, day(660, "27x8")).weightKg()).isEqualByComparingTo("16");
        }

        @Test
        void trasVolverSoloCuentanLasSesionesNuevas() {
            // antes del parón: 100 kg; al volver, 60x10 holgado -> no propone 102,5
            Suggestion s = suggest(BENCH, day(700, "100x8r2"), day(3, "60x10r2", "60x10r2"));
            assertThat(s.action()).isEqualTo(Action.SUBIR);
            assertThat(s.weightKg()).isEqualByComparingTo("62.5");
        }

        @Test
        void recalibraMasDeprisaSiSobranRepeticiones() {
            Suggestion s = suggest(BENCH, day(700, "100x8r2"), day(3, "60x10r3", "60x10r4"));
            assertThat(s.weightKg()).isEqualByComparingTo("65");
            assertThat(s.reason()).contains("recalibrando");

            Params careful = new Params(BENCH.range(), BENCH.incrementKg(), "externa", "hombro");
            assertThat(suggest(careful, day(700, "100x8r2"), day(3, "60x10r3", "60x10r4")).weightKg())
                .isEqualByComparingTo("62.5");
        }

        @Test
        void laRecalibracionAcabaCercaDelPesoDeAntes() {
            // 65 kg ya es más del 90 % de 70: progresión normal
            Suggestion s = suggest(BENCH, day(700, "70x8r2"), day(3, "65x10r4", "65x10r4"));
            assertThat(s.weightKg()).isEqualByComparingTo("67.5");
            assertThat(s.reason()).doesNotContain("recalibrando");
        }
    }

    @Test
    void sinSeriesDeTrabajoNoHaySugerencia() {
        assertThat(suggest(BENCH, day(3, "c40x10"))).isNull();
        assertThat(LoadProgression.suggest(List.of(), BENCH, TODAY)).isNull();
    }

    // --- helpers: "60x10r2" = 60 kg × 10 con RIR 2; "c" delante = calentamiento ---

    private static Suggestion suggest(Params p, Performance... sessions) {
        return LoadProgression.suggest(Arrays.asList(sessions), p, TODAY);
    }

    private static Performance day(int daysAgo, String... sets) {
        LocalDate d = TODAY.minusDays(daysAgo);
        List<WorkSet> list = new ArrayList<>();
        for (String s : sets) {
            boolean warmup = s.startsWith("c");
            String[] parts = s.replace("c", "").split("[xr]");
            BigDecimal w = new BigDecimal(parts[0]);
            list.add(new WorkSet(warmup ? "calentamiento" : "efectiva", w, Integer.parseInt(parts[1]),
                    parts.length > 2 ? new BigDecimal(parts[2]) : null, w));
        }
        return new Performance(UUID.randomUUID(), d.atTime(18, 0).toInstant(ZoneOffset.UTC), d, list);
    }
}
