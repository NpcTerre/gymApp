package com.npcterre.gymapp.training;

import java.math.BigDecimal;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.npcterre.gymapp.config.CurrentUser;

@RestController
@RequestMapping("/api/training")
class TrainingSettingsController {

    private final TrainingSettingsService settings;
    private final GymService gyms;
    private final CurrentUser currentUser;

    TrainingSettingsController(TrainingSettingsService settings, GymService gyms, CurrentUser currentUser) {
        this.settings = settings;
        this.gyms = gyms;
        this.currentUser = currentUser;
    }

    /** Objetivo y series semanales objetivo de cada músculo. */
    @GetMapping("/settings")
    Settings get() {
        TrainingSettingsService.Profile profile = settings.profile(currentUser.id());
        return new Settings(profile.goal().code(), profile.carefulAreas(), TrainingSettingsService.CAREFUL_AREAS,
                settings.muscleTargets(currentUser.id()), gyms.gyms(currentUser.id()));
    }

    @PutMapping("/settings")
    Settings setGoal(@Valid @RequestBody GoalRequest body) {
        try {
            settings.setProfile(currentUser.id(), TrainingGoal.fromCode(body.goal()), body.carefulAreas());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        return get();
    }

    /**
     * Gimnasio actual. Con {@code since}, las sesiones desde ese día pasan a
     * ese gimnasio (p. ej. las apuntadas allí antes de indicarlo).
     */
    @PutMapping("/gym")
    Settings setGym(@Valid @RequestBody GymRequest body) {
        gyms.setCurrent(currentUser.id(), body.name(), body.since());
        return get();
    }

    @DeleteMapping("/gym")
    Settings clearGym() {
        gyms.clearCurrent(currentUser.id());
        return get();
    }

    @PutMapping("/muscles/{code}/target")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setMuscleTarget(@PathVariable String code, @Valid @RequestBody MuscleTargetRequest body) {
        settings.setMuscleTarget(currentUser.id(), code, body.minSets(), body.maxSets());
    }

    @DeleteMapping("/muscles/{code}/target")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resetMuscleTarget(@PathVariable String code) {
        settings.resetMuscleTarget(currentUser.id(), code);
    }

    @PutMapping("/exercises/{id}/rep-range")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setRepRange(@PathVariable long id, @Valid @RequestBody RepRangeRequest body) {
        settings.setRepRange(currentUser.id(), id, body.repMin(), body.repMax(), body.incrementKg());
    }

    @DeleteMapping("/exercises/{id}/rep-range")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resetRepRange(@PathVariable long id) {
        settings.resetRepRange(currentUser.id(), id);
    }

    record Settings(String goal, List<String> carefulAreas, List<String> availableAreas,
                    List<TrainingSettingsService.MuscleTarget> muscles, List<GymService.GymSummary> gyms) {
    }

    record GymRequest(@NotBlank @Size(max = 80) String name, java.time.LocalDate since) {
    }

    record GoalRequest(@NotNull String goal, List<String> carefulAreas) {
    }

    record MuscleTargetRequest(@NotNull @DecimalMin("0") @DecimalMax("60") BigDecimal minSets,
                               @NotNull @DecimalMin("0") @DecimalMax("60") BigDecimal maxSets) {
    }

    record RepRangeRequest(@Min(1) @Max(30) int repMin, @Min(1) @Max(30) int repMax,
                           @DecimalMin("0.25") @DecimalMax("20") BigDecimal incrementKg) {
    }
}
