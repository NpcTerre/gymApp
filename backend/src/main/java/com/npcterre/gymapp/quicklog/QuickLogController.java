package com.npcterre.gymapp.quicklog;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.npcterre.gymapp.config.CurrentUser;

@RestController
@RequestMapping("/api/quick-log")
class QuickLogController {

    private final QuickLogService quickLog;
    private final CurrentUser currentUser;

    QuickLogController(QuickLogService quickLog, CurrentUser currentUser) {
        this.quickLog = quickLog;
        this.currentUser = currentUser;
    }

    /** Interpreta una o varias líneas ("Press plano libre 40-10/50-8/45-8"). */
    @PostMapping("/parse")
    List<QuickLogService.QuickLogLine> parse(@Valid @RequestBody ParseRequest request) {
        return quickLog.parse(currentUser.id(), request.text());
    }

    record ParseRequest(@NotBlank @Size(max = 4000) String text) {
    }
}
