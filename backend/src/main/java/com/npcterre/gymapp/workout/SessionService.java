package com.npcterre.gymapp.workout;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.npcterre.gymapp.catalog.Exercise;
import com.npcterre.gymapp.catalog.ExerciseRepository;
import com.npcterre.gymapp.training.GymService;

@Service
public class SessionService {

    /** Lo máximo que dura un entreno (el mismo tope que MAX_SESSION_MS en la PWA). */
    static final Duration MAX_DURATION = Duration.ofHours(3);

    private final WorkoutSessionRepository sessions;
    private final ExerciseRepository exercises;
    private final GymService gyms;

    public SessionService(WorkoutSessionRepository sessions, ExerciseRepository exercises, GymService gyms) {
        this.sessions = sessions;
        this.exercises = exercises;
        this.gyms = gyms;
    }

    /**
     * Crea o sustituye la sesión completa (PUT idempotente). Reenviar la misma
     * sesión desde la cola offline deja la base de datos igual.
     */
    @Transactional
    public SessionDto save(UUID userId, SessionDto dto) {
        validateExercises(userId, dto.exercises().stream().map(SessionDto.ExerciseEntry::exerciseId).toList());

        WorkoutSession session = sessions.findById(dto.id())
            .map(existing -> {
                if (!existing.getUserId().equals(userId)) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                }
                // Se borran los hijos antes de reinsertarlos: Hibernate ejecuta los
                // INSERT antes que los DELETE en un mismo flush, y como los ids se
                // conservan, chocarían con las filas antiguas.
                existing.getExercises().clear();
                sessions.flush();
                return existing;
            })
            // Una sesión nueva se guarda en el gimnasio actual; al reenviarla lo conserva.
            .orElseGet(() -> new WorkoutSession(dto.id(), userId, gyms.currentGymId(userId).orElse(null)));

        session.update(dto.label(), dto.startedAt(), cappedEnd(dto), dto.sessionRpe(), dto.notes());
        for (SessionDto.ExerciseEntry entry : dto.exercises()) {
            SessionExercise se = session.addExercise(entry.id(), entry.exerciseId(), entry.notes());
            for (SessionDto.SetEntry set : entry.sets()) {
                se.addSet(new ExerciseSet.Values(set.id(), set.setType(), set.weightKg(), set.reps(),
                        set.rir(), set.rawInput(), set.performedAt()));
            }
        }
        return toDto(sessions.saveAndFlush(session));
    }

    @Transactional(readOnly = true)
    public SessionDto get(UUID userId, UUID id) {
        return sessions.findByIdAndUserId(id, userId)
            .map(this::toDto)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public List<SessionDto> list(UUID userId, Instant from, Instant to, int limit) {
        List<WorkoutSession> found = (from != null || to != null)
            ? sessions.findByUserIdAndStartedAtBetweenOrderByStartedAtDesc(userId,
                    from == null ? Instant.EPOCH : from, to == null ? Instant.now().plusSeconds(86_400) : to)
            : sessions.findByUserIdOrderByStartedAtDesc(userId, Limit.of(limit));
        return found.stream().map(this::toDto).toList();
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        sessions.findByIdAndUserId(id, userId).ifPresent(sessions::delete);
    }

    /**
     * "Repetir sesión anterior": devuelve un borrador (no guardado) con los
     * mismos ejercicios, pesos y repeticiones de la última sesión con esa
     * etiqueta, o de la última sesión si no se indica. Todos los ids son
     * nuevos, así que el cliente puede editarlo y guardarlo con un PUT.
     */
    @Transactional(readOnly = true)
    public SessionDto repeat(UUID userId, String label) {
        WorkoutSession last = (label == null || label.isBlank()
                ? sessions.findFirstByUserIdOrderByStartedAtDesc(userId)
                : sessions.findFirstByUserIdAndLabelIgnoreCaseOrderByStartedAtDesc(userId, label.strip()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No hay ninguna sesión anterior"));

        SessionDto previous = toDto(last);
        List<SessionDto.ExerciseEntry> entries = previous.exercises().stream()
            .map(e -> new SessionDto.ExerciseEntry(UUID.randomUUID(), e.exerciseId(), e.exerciseName(), null,
                    e.sets().stream()
                        .map(s -> new SessionDto.SetEntry(UUID.randomUUID(), s.setType(), s.weightKg(), s.reps(),
                                null, null, null))
                        .toList()))
            .toList();
        return new SessionDto(UUID.randomUUID(), previous.label(), Instant.now(), null, null, null, entries);
    }

    /**
     * Hora de fin sin pasar del máximo. Una sesión más larga es una que se quedó
     * abierta: termina en su última serie y, como mucho, a las 3 horas. Se corrige
     * en vez de rechazarla para no perder las series de quien use una versión
     * antigua de la app o las tenga en la cola sin enviar.
     */
    private static Instant cappedEnd(SessionDto dto) {
        Instant start = dto.startedAt();
        Instant limit = start.plus(MAX_DURATION);
        if (dto.endedAt() == null || !dto.endedAt().isAfter(limit)) {
            return dto.endedAt();
        }
        Instant last = dto.exercises().stream()
            .flatMap(e -> e.sets().stream())
            .map(SessionDto.SetEntry::performedAt)
            .filter(Objects::nonNull)
            .max(Instant::compareTo)
            .orElse(limit);
        if (last.isBefore(start)) {
            return start;
        }
        return last.isAfter(limit) ? limit : last;
    }

    private void validateExercises(UUID userId, Collection<Long> ids) {
        Set<Long> unique = Set.copyOf(ids);
        long visible = exercises.findAllById(unique).stream()
            .filter(e -> e.getOwnerId() == null || e.getOwnerId().equals(userId))
            .count();
        if (visible != unique.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ejercicio desconocido");
        }
    }

    private SessionDto toDto(WorkoutSession s) {
        Map<Long, String> names = exercises.findAllById(
                s.getExercises().stream().map(SessionExercise::getExerciseId).collect(Collectors.toSet()))
            .stream().collect(Collectors.toMap(Exercise::getId, Exercise::getName, (a, b) -> a));

        List<SessionDto.ExerciseEntry> entries = s.getExercises().stream()
            .map(se -> new SessionDto.ExerciseEntry(se.getId(), se.getExerciseId(), names.get(se.getExerciseId()),
                    se.getNotes(),
                    se.getSets().stream()
                        .map(set -> new SessionDto.SetEntry(set.getId(), set.getSetType(), set.getWeightKg(),
                                set.getReps(), set.getRir(), set.getRawInput(), set.getPerformedAt()))
                        .toList()))
            .toList();
        return new SessionDto(s.getId(), s.getLabel(), s.getStartedAt(), s.getEndedAt(), s.getSessionRpe(),
                s.getNotes(), entries);
    }
}
