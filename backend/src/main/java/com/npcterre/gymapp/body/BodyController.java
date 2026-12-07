package com.npcterre.gymapp.body;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;

import org.springframework.format.annotation.DateTimeFormat;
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

import com.npcterre.gymapp.config.CurrentUser;

@RestController
@RequestMapping("/api/body")
class BodyController {

    private final BodyService body;
    private final CurrentUser currentUser;

    BodyController(BodyService body, CurrentUser currentUser) {
        this.body = body;
        this.currentUser = currentUser;
    }

    @GetMapping("/measurements")
    List<BodyMeasurementDto> list(@RequestParam(defaultValue = "365") int days) {
        return body.list(currentUser.id(), LocalDate.now().minusDays(Math.clamp(days, 1, 3650)));
    }

    @PutMapping("/measurements/{day}")
    BodyMeasurementDto save(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day,
                            @Valid @RequestBody BodyMeasurementDto measurement) {
        return body.save(currentUser.id(), day, measurement);
    }

    @DeleteMapping("/measurements/{day}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day) {
        body.delete(currentUser.id(), day);
    }

    @GetMapping("/settings")
    BodySettingsDto settings() {
        return body.settings(currentUser.id());
    }

    @PutMapping("/settings")
    BodySettingsDto saveSettings(@Valid @RequestBody BodySettingsDto settings) {
        return body.saveSettings(currentUser.id(), settings);
    }

    @GetMapping("/relative-strength")
    List<RelativeStrengthPoint> relativeStrength(@RequestParam(defaultValue = "12") int weeks,
                                                 @RequestParam(defaultValue = "4") int top) {
        return body.relativeStrength(currentUser.id(), LocalDate.now().minusWeeks(Math.clamp(weeks, 1, 104)),
                Math.clamp(top, 1, 10));
    }
}
