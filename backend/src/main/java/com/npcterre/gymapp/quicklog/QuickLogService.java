package com.npcterre.gymapp.quicklog;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.npcterre.gymapp.catalog.ExerciseMatch;
import com.npcterre.gymapp.catalog.ExerciseSearchService;

/**
 * Entrada rápida: texto -> series + ejercicio candidato. No guarda nada; la
 * PWA enseña el resultado, el usuario confirma (o elige otro candidato) y
 * entonces se guarda la sesión y, si hacía falta, el alias aprendido.
 */
@Service
public class QuickLogService {

    private final NotationParser parser = new NotationParser();
    private final ExerciseSearchService search;

    public QuickLogService(ExerciseSearchService search) {
        this.search = search;
    }

    public List<QuickLogLine> parse(UUID userId, String text) {
        return text.lines()
            .map(String::strip)
            .filter(l -> !l.isEmpty())
            .map(parser::parse)
            .map(line -> new QuickLogLine(line, candidates(userId, line)))
            .toList();
    }

    private List<ExerciseMatch> candidates(UUID userId, ParsedLine line) {
        return line.exerciseText().isEmpty() ? List.of() : search.search(userId, line.exerciseText(), 3);
    }

    /**
     * @param candidates ejercicios posibles, el mejor primero. Si el primero es
     *                   exacto ({@code score == 1}) no hace falta confirmar.
     */
    public record QuickLogLine(ParsedLine parsed, List<ExerciseMatch> candidates) {
    }
}
