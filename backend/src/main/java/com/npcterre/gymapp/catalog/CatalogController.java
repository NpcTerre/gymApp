package com.npcterre.gymapp.catalog;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.npcterre.gymapp.config.CurrentUser;

@RestController
@RequestMapping("/api/exercises")
class CatalogController {

    private final ExerciseSearchService search;
    private final ExerciseRepository exercises;
    private final CurrentUser currentUser;

    CatalogController(ExerciseSearchService search, ExerciseRepository exercises, CurrentUser currentUser) {
        this.search = search;
        this.exercises = exercises;
        this.currentUser = currentUser;
    }

    /** Autocompletado. Sin texto devuelve los ejercicios usados recientemente. */
    @GetMapping
    List<ExerciseMatch> search(@RequestParam(required = false) String q,
                               @RequestParam(defaultValue = "8") int limit) {
        int safeLimit = Math.clamp(limit, 1, 50);
        if (q == null || q.isBlank()) {
            return search.recent(currentUser.id(), safeLimit);
        }
        return search.search(currentUser.id(), q, safeLimit);
    }

    /** Catálogo completo con alias, para buscar sin conexión desde la PWA. */
    @GetMapping("/catalog")
    List<ExerciseSearchService.CatalogEntry> catalog() {
        return search.catalog(currentUser.id());
    }

    @GetMapping("/{id}")
    Exercise get(@PathVariable long id) {
        return exercises.findById(id)
            .filter(e -> e.getOwnerId() == null || e.getOwnerId().equals(currentUser.id()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** El usuario confirma que "press plano libre" es este ejercicio: se aprende el alias. */
    @PostMapping("/{id}/aliases")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void addAlias(@PathVariable long id, @Valid @RequestBody AliasRequest request) {
        get(id);
        search.learnAlias(currentUser.id(), id, request.alias().strip(), "aprendido");
    }

    record AliasRequest(@NotBlank @Size(max = 80) String alias) {
    }
}
