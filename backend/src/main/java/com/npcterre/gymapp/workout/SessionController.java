package com.npcterre.gymapp.workout;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.npcterre.gymapp.config.CurrentUser;

@RestController
@RequestMapping("/api/sessions")
class SessionController {

    private final SessionService sessions;
    private final CurrentUser currentUser;

    SessionController(SessionService sessions, CurrentUser currentUser) {
        this.sessions = sessions;
        this.currentUser = currentUser;
    }

    @GetMapping
    List<SessionDto> list(@RequestParam(required = false) Instant from,
                          @RequestParam(required = false) Instant to,
                          @RequestParam(defaultValue = "20") int limit) {
        return sessions.list(currentUser.id(), from, to, Math.clamp(limit, 1, 200));
    }

    /** Borrador para "repetir sesión anterior" (opcionalmente de una etiqueta: "Empuje"). */
    @GetMapping("/repeat")
    SessionDto repeat(@RequestParam(required = false) String label) {
        return sessions.repeat(currentUser.id(), label);
    }

    @GetMapping("/{id}")
    SessionDto get(@PathVariable UUID id) {
        return sessions.get(currentUser.id(), id);
    }

    @PutMapping("/{id}")
    SessionDto save(@PathVariable UUID id, @Valid @RequestBody SessionDto body) {
        if (!id.equals(body.id())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El id de la URL y el del cuerpo no coinciden");
        }
        return sessions.save(currentUser.id(), body);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        sessions.delete(currentUser.id(), id);
    }
}
