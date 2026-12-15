package io.unieats.menu;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class MenuErrors {
    private MenuErrors() {
    }

    static ResponseStatusException missing(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    static void check(boolean valid, String message) {
        if (!valid)
            throw invalid(message);
    }
}
