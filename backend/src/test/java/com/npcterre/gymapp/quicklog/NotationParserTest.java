package com.npcterre.gymapp.quicklog;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.npcterre.gymapp.workout.SetType;

class NotationParserTest {

    private final NotationParser parser = new NotationParser();

    @Test
    void parsesTheOldNotepadFormat() {
        ParsedLine line = parser.parse("Press Plano Libre 40-10/50-8/45-8");

        assertThat(line.exerciseText()).isEqualTo("press plano libre");
        assertThat(line.warnings()).isEmpty();
        assertThat(line.sets()).extracting(ParsedSet::weightKg, ParsedSet::reps).containsExactly(
                org.assertj.core.groups.Tuple.tuple(new BigDecimal("40"), 10),
                org.assertj.core.groups.Tuple.tuple(new BigDecimal("50"), 8),
                org.assertj.core.groups.Tuple.tuple(new BigDecimal("45"), 8));
        assertThat(line.sets()).allMatch(s -> s.type() == SetType.efectiva && s.rir() == null);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            press banca 60x8                | press banca  | 60   | 8  | 1
            press banca 60 x 8              | press banca  | 60   | 8  | 1
            Press banca: 60*8               | press banca  | 60   | 8  | 1
            press banca - 60-8              | press banca  | 60   | 8  | 1
            press banca 62,5-6              | press banca  | 62.5 | 6  | 1
            press banca 62.5kg x 6          | press banca  | 62.5 | 6  | 1
            remo barra 3x10@60              | remo barra   | 60   | 10 | 3
            remo barra 3 x 10 @ 60kg        | remo barra   | 60   | 10 | 3
            sentadilla 100-5x3              | sentadilla   | 100  | 5  | 3
            sentadilla 100x5x3              | sentadilla   | 100  | 5  | 3
            dominadas 10                    | dominadas    | 0    | 10 | 1
            dominadas +10-6                 | dominadas    | 10   | 6  | 1
            prensa 45 200-10                | prensa 45    | 200  | 10 | 1
            """)
    void understandsCommonVariants(String input, String name, String weight, int reps, int count) {
        ParsedLine line = parser.parse(input);

        assertThat(line.warnings()).isEmpty();
        assertThat(line.exerciseText()).isEqualTo(name);
        assertThat(line.sets()).hasSize(count)
            .allSatisfy(s -> {
                assertThat(s.weightKg()).isEqualByComparingTo(weight);
                assertThat(s.reps()).isEqualTo(reps);
            });
    }

    @Test
    void readsRirAndRpeInlineOrAsSeparateToken() {
        ParsedLine line = parser.parse("press banca 60-8r2 / 62,5-6 rir 1 / 65-4 rpe9.5");

        assertThat(line.warnings()).isEmpty();
        assertThat(line.sets()).extracting(ParsedSet::rir)
            .usingElementComparator(BigDecimal::compareTo)
            .containsExactly(new BigDecimal("2"), new BigDecimal("1"), new BigDecimal("0.5"));
    }

    @Test
    void marksWarmupSets() {
        ParsedLine line = parser.parse("sentadilla c40-10 c60-5 100-5x2");

        assertThat(line.sets()).extracting(ParsedSet::type).containsExactly(
                SetType.calentamiento, SetType.calentamiento, SetType.efectiva, SetType.efectiva);
    }

    @Test
    void bodyweightSetsWithOnlyReps() {
        ParsedLine line = parser.parse("Dominadas 10/8/7");

        assertThat(line.exerciseText()).isEqualTo("dominadas");
        assertThat(line.sets()).extracting(ParsedSet::reps).containsExactly(10, 8, 7);
        assertThat(line.sets()).allMatch(s -> s.weightKg().signum() == 0);
    }

    @Test
    void keepsTheRawTokenForTraceability() {
        ParsedLine line = parser.parse("curl z 30-10 r2");

        assertThat(line.sets()).singleElement().extracting(ParsedSet::raw).isEqualTo("30-10 r2");
        assertThat(line.raw()).isEqualTo("curl z 30-10 r2");
    }

    @Test
    void reportsWhatItDoesNotUnderstandInsteadOfDroppingItSilently() {
        ParsedLine line = parser.parse("press banca 60-8 / sesenta por ocho / 0-500");

        assertThat(line.sets()).hasSize(1);
        assertThat(line.warnings()).hasSize(4); // "sesenta", "por", "ocho", "0-500"
    }

    @Test
    void warnsWhenThereIsNoNameOrNoSets() {
        assertThat(parser.parse("60-8/60-8").warnings()).contains("Falta el nombre del ejercicio");
        assertThat(parser.parse("press banca").warnings()).contains("No hay ninguna serie");
        assertThat(parser.parse("").sets()).isEqualTo(List.of());
    }
}
