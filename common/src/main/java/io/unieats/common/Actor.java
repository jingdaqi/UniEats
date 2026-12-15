package io.unieats.common;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public record Actor(long id, String role, long shopId) {
    private static final ThreadLocal<Actor> LOCAL = new ThreadLocal<>();

    static void bind(Actor actor) {
        LOCAL.set(actor);
    }

    static void clear() {
        LOCAL.remove();
    }

    public static Actor current() {
        Actor actor = LOCAL.get();
        if (actor == null)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        return actor;
    }

    public static Actor require(String role) {
        Actor actor = current();
        if (!role.equals(actor.role()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "当前账户无权操作");
        return actor;
    }
}
