package com.npcterre.gymapp.metrics;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.npcterre.gymapp.config.CurrentUser;

@RestController
@RequestMapping("/api/metrics")
class MetricsController {

    private static final ZoneId ZONE = ZoneId.of("Europe/Madrid");

    private final MetricsService metrics;
    private final CurrentUser currentUser;

    MetricsController(MetricsService metrics, CurrentUser currentUser) {
        this.metrics = metrics;
        this.currentUser = currentUser;
    }

    @GetMapping("/progression/{exerciseId}")
    List<MetricsService.ProgressionPoint> progression(@PathVariable long exerciseId,
                                                      @RequestParam(defaultValue = "180") int days) {
        return metrics.progression(currentUser.id(), exerciseId, LocalDate.now().minusDays(Math.clamp(days, 1, 3650)));
    }

    /** Series efectivas por músculo y semana, con su objetivo, listas para el panel. */
    @GetMapping("/muscle-volume")
    MetricsService.MuscleVolume muscleVolume(@RequestParam(defaultValue = "8") int weeks) {
        return metrics.muscleVolume(currentUser.id(), LocalDate.now(ZONE), Math.clamp(weeks, 1, 52));
    }

    @GetMapping("/records")
    List<MetricsService.ExerciseRecords> records() {
        return metrics.records(currentUser.id());
    }

    @GetMapping("/records/{exerciseId}/reps")
    List<MetricsService.RepRecord> repRecords(@PathVariable long exerciseId) {
        return metrics.repRecords(currentUser.id(), exerciseId);
    }

    @GetMapping("/weekly-volume")
    List<MetricsService.WeeklyMuscleVolume> weeklyVolume(@RequestParam(defaultValue = "8") int weeks) {
        return metrics.weeklyVolume(currentUser.id(), LocalDate.now().minusWeeks(Math.clamp(weeks, 1, 104)));
    }
}
