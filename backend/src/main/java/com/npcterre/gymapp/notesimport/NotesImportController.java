package com.npcterre.gymapp.notesimport;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.npcterre.gymapp.config.CurrentUser;

/**
 * Importar notas antiguas desde la app, cada cuenta en la suya:
 * <ol>
 *   <li>{@code POST /preview}: qué se ha entendido, cada nombre con sugerencias y los avisos. No guarda nada.</li>
 *   <li>{@code POST /}: vuelve a leer las mismas notas con los nombres elegidos y guarda las sesiones.</li>
 *   <li>{@code DELETE /}: deshace, borrando sólo lo que creó una importación.</li>
 * </ol>
 */
@RestController
@RequestMapping("/api/import/notes")
class NotesImportController {

    private final NotesImportService imports;
    private final CurrentUser currentUser;

    NotesImportController(NotesImportService imports, CurrentUser currentUser) {
        this.imports = imports;
        this.currentUser = currentUser;
    }

    record NoteFile(@Size(max = 200) String name, @NotNull @Size(max = 200_000) String text) {
    }

    record PreviewRequest(@NotEmpty @Size(max = 50) List<@Valid NoteFile> notes,
                          @Min(2000) @Max(2100) Integer year) {
    }

    record DecisionRequest(@NotNull @Size(max = 500) String key, Long exerciseId, Boolean ignore) {
    }

    record ImportRequest(@NotEmpty @Size(max = 50) List<@Valid NoteFile> notes,
                         @Min(2000) @Max(2100) Integer year,
                         @NotNull @Size(max = 5000) List<@Valid DecisionRequest> decisions,
                         @Size(max = 60) String zone) {
    }

    @PostMapping("/preview")
    NotesImportService.Preview preview(@Valid @RequestBody PreviewRequest request) {
        return imports.preview(currentUser.id(), files(request.notes()), request.year());
    }

    @PostMapping
    NotesImportService.Result importNotes(@Valid @RequestBody ImportRequest request) {
        List<NotesImportService.Decision> decisions = request.decisions().stream()
                .map(d -> new NotesImportService.Decision(d.key(), d.exerciseId(), Boolean.TRUE.equals(d.ignore())))
                .toList();
        return imports.commit(currentUser.id(), files(request.notes()), request.year(), decisions, zone(request.zone()));
    }

    /** Cuántas sesiones importadas tiene la cuenta (para ofrecer deshacer). */
    @GetMapping
    Map<String, Integer> imported() {
        return Map.of("imported", imports.countImported(currentUser.id()));
    }

    @DeleteMapping
    Map<String, Integer> undo() {
        return Map.of("deleted", imports.undo(currentUser.id()));
    }

    /** El mensaje llega a la pantalla tal cual ("Ejercicio desconocido", "Son 1200 sesiones..."). */
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> error(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode())
                .body(Map.of("message", e.getReason() == null ? "Error al importar" : e.getReason()));
    }

    private static List<NotesImportService.NoteFile> files(List<NoteFile> notes) {
        return notes.stream().map(n -> new NotesImportService.NoteFile(n.name(), n.text())).toList();
    }

    private static ZoneId zone(String zone) {
        if (zone == null || zone.isBlank()) {
            return ZoneId.of("Europe/Madrid");
        }
        try {
            return ZoneId.of(zone);
        } catch (DateTimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Zona horaria desconocida: " + zone);
        }
    }
}
