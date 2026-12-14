package com.npcterre.gymapp.notesimport;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.npcterre.gymapp.quicklog.ParsedSet;
import com.npcterre.gymapp.workout.SetType;

/**
 * Lectura de notas en Java. Repite casos de {@code tools/import/tests} (el
 * importador de Python) y añade las notas escritas en frases (sólo en Java).
 * Datos inventados.
 */
class NotesReaderTest {

    private static NotesReader.Result read(String text, Integer year) {
        return NotesReader.read(text, "notas.txt", year);
    }

    private static List<String> sets(NotesReader.ReadExercise e) {
        return e.sets.stream().map(s -> s.weightKg().stripTrailingZeros().toPlainString() + "x" + s.reps()).toList();
    }

    // --- Fechas (test_dates.py) -------------------------------------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", value = {
        "12/03/2023|12|3|2023|-|-",
        "12-03-23|12|3|2023|-|-",
        "2023-03-12|12|3|2023|-|-",
        "12/3 Pecho y tríceps|12|3|-|Pecho y tríceps|-",
        "Lunes 12/3|12|3|-|-|-",
        "miércoles, 12 de marzo de 2023|12|3|2023|-|-",
        "12 sept. 23|12|9|2023|-|-",
        "--- 12/03/2023 Empuje ---|12|3|2023|Empuje|-",
        "14 tarde octubre|14|10|-|-|-",
        "Pierna B 8 diciembre|8|12|-|-|Pierna B",
        "Día 1 14/03/2026: Empuje (Pecho)|14|3|2026|Empuje (Pecho)|-",
        "Sesión 12 3/4: Pierna|3|4|-|Pierna|-",
        "Día 14/03|14|3|-|-|-",
    })
    void recognisesDateHeaders(String line, int day, int month, Integer year, String label, String prefix) {
        assertThat(NoteDates.detect(line)).isEqualTo(new NoteDates.Header(day, month, year, label, prefix));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Dominadas 10/8/7", "10/8/7", "60-8", "40/10", "12/13", "10/8 9", "Pecho",
        "Gemelo prensa 120/200-9", "Fui a otro gimnasio el sábado", "Diagonal 3 series"})
    void doesNotMistakeSetsForDates(String line) {
        assertThat(NoteDates.detect(line)).isNull();
    }

    @Test
    void guessesTheYearAndCrossesNewYear() {
        assertThat(NoteDates.resolve(new NoteDates.Header(8, 1, null, null, null), 2023, 12).date())
            .isEqualTo(LocalDate.of(2024, 1, 8));
        assertThat(NoteDates.resolve(new NoteDates.Header(28, 12, null, null, null), 2024, 1).date())
            .isEqualTo(LocalDate.of(2023, 12, 28));
    }

    // --- Dialecto (test_dialecto.py) --------------------------------------------

    @Test
    void readsTheFreeNotation() {
        NoteDialect.Line multi = NoteDialect.interpret("Multi 0/10/20/40-8/40-6");
        assertThat(multi.exercises().getFirst().warmups).hasSize(3);
        assertThat(multi.exercises().getFirst().sets).extracting(ParsedSet::reps).containsExactly(8, 6);

        NoteDialect.Line drop = NoteDialect.interpret("Laterales 40-12/40-9d25-8d");
        assertThat(drop.exercises().getFirst().sets).extracting(ParsedSet::type)
            .containsExactly(SetType.efectiva, SetType.efectiva, SetType.dropset);
        assertThat(drop.warnings()).isEmpty();

        NoteDialect.Line half = NoteDialect.interpret("Jalón 80-9’5");
        assertThat(half.exercises().getFirst().sets.getFirst().reps()).isEqualTo(9);

        NoteDialect.Line superset = NoteDialect.interpret("Tríceps V Bi serie laterales 65-10 10-12/ 65-8 10-10-3p");
        assertThat(superset.exercises()).extracting(e -> e.name).containsExactly("tríceps v", "laterales");

        assertThat(NoteDialect.interpret("Hip thrust 90-9s70-8d").warnings())
            .anyMatch(w -> w.contains("No entiendo \"s70-8d\""));
        assertThat(NoteDialect.interpret("Prensa 60-99999999999").exercises().getFirst().sets)
            .allMatch(s -> s.reps() <= 100); // sin desbordar, como en Python
    }

    // --- Notas (test_notes.py) --------------------------------------------------

    @Test
    void buildsSessionsFromNotes() {
        NotesReader.Result r = read("""
                12/09/2023 Pecho
                Press Plano Libre 40-10/50-8/45-8
                Fondos 10/9/8

                14/9
                Espalda
                Press militar
                30-8/32,5-6
                """, null);
        assertThat(r.sessions()).extracting(s -> s.date, s -> s.label)
            .containsExactly(org.assertj.core.groups.Tuple.tuple(LocalDate.of(2023, 9, 12), "Pecho"),
                org.assertj.core.groups.Tuple.tuple(LocalDate.of(2023, 9, 14), "Espalda"));
        assertThat(r.sessions().get(1).yearGuessed).isTrue();
        assertThat(r.sessions().get(1).exercises.getFirst().text).isEqualTo("press militar");
        assertThat(sets(r.sessions().get(1).exercises.getFirst())).containsExactly("30x8", "32.5x6");
        assertThat(r.warnings()).isEmpty();
    }

    @Test
    void reportsWhatItDoesNotUnderstand() {
        NotesReader.Result r = read("Press banca 60-8\n12/3\nSentadilla 100-5\n", null);
        assertThat(r.sessions()).isEmpty();
        assertThat(r.warnings()).extracting(NotesReader.Warning::reason)
            .contains("Sin fecha: no se importa", "Fecha sin año: indica el año de las primeras notas");
        assertThat(read("12/3\nSentadilla 100-5\n", 2022).sessions().getFirst().date)
            .isEqualTo(LocalDate.of(2022, 3, 12));
    }

    @Test
    void sameDateInTwoRoutinesAreTwoSessions() {
        NotesReader.Result r = read("# Pierna\n1/2/2024\nPrensa 200-10\n# Torso\n1/2/2024\nRemo barra 60-8\n", null);
        assertThat(r.sessions()).extracting(s -> s.routine).containsExactly("Pierna", "Torso");
    }

    // --- Notas en frases (plan + registro) --------------------------------------

    @Test
    void readsPlanAndLogWrittenAsSentences() {
        NotesReader.Result r = read("""
                Día 1 02/02/2026: Pierna (Cuádriceps, Glúteo)

                Sentadilla (Barra o Multipower): 3 series x 6-10 reps.
                - Registro: primera serie 10 reps con 60kg, segunda serie 8 reps con 70kg, tercera serie 6 reps con 70kg
                Prensa: 3 series x 10-12 reps.
                - Registro: 120 kg y 12reps en las tres series
                Zancadas (Mancuernas): 3 series x 10 reps.
                - Registro: 8'5kg por mano, las 3 series a 10 reps
                Extensión de cuádriceps: 3 series x 12-15 reps.
                - Registro: 40 kg. Primera serie 15reps, segunda serie 12, tercera serie reps
                Curl femoral: 3 series x 10-12 reps.
                - Registro: 30kg primera serie
                Gemelo: 4 series x 15 reps.
                -
                """, null);
        assertThat(r.sessions()).hasSize(1);
        NotesReader.Session s = r.sessions().getFirst();
        assertThat(s.date).isEqualTo(LocalDate.of(2026, 2, 2));
        assertThat(s.label).isEqualTo("Pierna");
        assertThat(s.notes).containsExactly("Cuádriceps, Glúteo");
        assertThat(s.exercises).extracting(e -> e.text)
            .containsExactly("sentadilla", "prensa", "zancadas", "extensión de cuádriceps", "curl femoral");
        assertThat(sets(s.exercises.get(0))).containsExactly("60x10", "70x8", "70x6");   // peso detrás
        assertThat(sets(s.exercises.get(1))).containsExactly("120x12", "120x12", "120x12");
        assertThat(sets(s.exercises.get(2))).containsExactly("8.5x10", "8.5x10", "8.5x10");
        assertThat(sets(s.exercises.get(3))).containsExactly("40x15", "40x12");           // la 3ª sin reps
        assertThat(s.exercises.get(3).incomplete).isEqualTo(1);
        assertThat(s.exercises.get(4).sets).isEmpty();                                     // no se inventa
        assertThat(s.exercises.get(0).comments).contains("Barra o Multipower")
            .anyMatch(c -> c.startsWith("Registro: primera serie 10 reps con 60kg"));
        assertThat(r.warnings()).extracting(NotesReader.Warning::text, NotesReader.Warning::reason)
            .containsExactly(org.assertj.core.groups.Tuple.tuple("Gemelo", "Línea sin series: no se importa"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "6 kg primera serie 12reps, 10kg segunda serie 8 reps y  10 kg tercera serie 7 reps|6-12/10-8/10-7",
        "3x10 con 50kg|50-10/50-10/50-10",
        "60x8, 65x6|60-8/65-6",
        "10 reps|0-10",
        "hoy no pude|''",
    })
    void translatesLogSentences(String text, String notation) {
        assertThat(NoteProse.translate(text)).isEqualTo(notation);
    }

    // --- Ids --------------------------------------------------------------------

    @Test
    void uuid5MatchesPython() {
        // python -c "import uuid; print(uuid.uuid5(uuid.UUID('6a1d0c2e-3f4b-5a6c-8d7e-9f0a1b2c3d4e'), 'sesion:2025-11-03:empuje'))"
        UUID id = NotesImportService.uuid5(NotesImportService.ID_SPACE, "sesion:2025-11-03:empuje");
        assertThat(id.version()).isEqualTo(5);
        assertThat(id).hasToString(PYTHON_UUID5);
        assertThat(NotesImportService.key("Empuje", "Press Plano")).isEqualTo("empuje|press plano");
        assertThat(NotesImportService.normalize("Tríceps V (polea)")).isEqualTo("triceps v polea");
    }

    private static final String PYTHON_UUID5 = "9f453a7a-6a03-5139-96e2-04294cd5d987";
}
