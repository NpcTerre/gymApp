package com.npcterre.gymapp.quicklog;

import java.util.List;

/**
 * Resultado de interpretar una línea de texto rápido.
 *
 * @param exerciseText la parte que nombra el ejercicio, tal cual se escribió
 * @param warnings     trozos que no se han entendido (no se descartan en silencio)
 */
public record ParsedLine(String raw, String exerciseText, List<ParsedSet> sets, List<String> warnings) {
}
