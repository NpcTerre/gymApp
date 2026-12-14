package com.npcterre.gymapp.auth;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.npcterre.gymapp.config.CurrentUser;

/**
 * Gestión de cuentas, sólo para el propietario: crear la cuenta de un
 * compañero y ponerle una contraseña nueva si la olvida. No hay registro
 * abierto: nadie puede darse de alta solo. En la demo está desactivado.
 */
@RestController
@RequestMapping("/api/users")
class UsersController {

    record NewUser(@NotNull @Size(max = 30) String username, @Size(max = 60) String displayName,
                   @NotNull @Size(max = 200) String password) {
    }

    record NewPassword(@NotNull @Size(max = 200) String password) {
    }

    record Error(String message) {
    }

    private final UserAccounts accounts;
    private final CurrentUser currentUser;
    private final AuthProperties props;

    UsersController(UserAccounts accounts, CurrentUser currentUser, AuthProperties props) {
        this.accounts = accounts;
        this.currentUser = currentUser;
        this.props = props;
    }

    @GetMapping
    ResponseEntity<List<UserAccounts.Account>> list() {
        requireOwner();
        return ResponseEntity.ok(accounts.list());
    }

    @PostMapping
    ResponseEntity<UserAccounts.Account> create(@Valid @RequestBody NewUser body) {
        requireOwner();
        return ResponseEntity.status(HttpStatus.CREATED).body(accounts.create(body.username(), body.displayName(), body.password()));
    }

    @PutMapping("/{id}/password")
    ResponseEntity<Void> resetPassword(@PathVariable UUID id, @Valid @RequestBody NewPassword body) {
        requireOwner();
        return accounts.resetPassword(id, body.password())
            ? ResponseEntity.noContent().build()
            : ResponseEntity.notFound().build();
    }

    private void requireOwner() {
        if (props.demo() || !currentUser.isOwner()) {
            throw new NotOwner();
        }
    }

    static class NotOwner extends RuntimeException {
    }

    @ExceptionHandler(NotOwner.class)
    ResponseEntity<Error> notOwner() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new Error("Sólo el propietario puede gestionar cuentas"));
    }

    @ExceptionHandler(UserAccounts.InvalidAccount.class)
    ResponseEntity<Error> invalid(UserAccounts.InvalidAccount e) {
        return ResponseEntity.badRequest().body(new Error(e.getMessage()));
    }
}
