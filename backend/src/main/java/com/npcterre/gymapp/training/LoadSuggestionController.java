package com.npcterre.gymapp.training;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.npcterre.gymapp.config.CurrentUser;

@RestController
@RequestMapping("/api/training/load-suggestions")
class LoadSuggestionController {

    private static final ZoneId ZONE = ZoneId.of("Europe/Madrid");

    private final LoadSuggestionService suggestions;
    private final CurrentUser currentUser;

    LoadSuggestionController(LoadSuggestionService suggestions, CurrentUser currentUser) {
        this.suggestions = suggestions;
        this.currentUser = currentUser;
    }

    /** Sugerencia de carga para la próxima sesión de cada ejercicio hecho alguna vez. */
    @GetMapping
    List<LoadSuggestionService.LoadSuggestion> all() {
        return suggestions.suggestions(currentUser.id(), null, LocalDate.now(ZONE));
    }

    @GetMapping("/{exerciseId}")
    LoadSuggestionService.LoadSuggestion one(@PathVariable long exerciseId) {
        return suggestions.suggestions(currentUser.id(), exerciseId, LocalDate.now(ZONE)).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Sin series de ese ejercicio"));
    }
}
