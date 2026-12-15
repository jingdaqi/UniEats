package io.unieats.order;

import feign.FeignException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class OrderErrors {
    static ResponseStatusException bad(String s) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, s);
    }

    static ResponseStatusException missing(String s) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, s);
    }

    static ResponseStatusException conflict(String s) {
        return new ResponseStatusException(HttpStatus.CONFLICT, s);
    }

    static ResponseStatusException unavailable(String s) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, s);
    }

    static ResponseStatusException remote(FeignException e, String subject) {
        return switch (e.status()) {
        case 400, 422 -> bad(subject + "信息无效");
        case 404 -> missing(subject + "不存在");
        case 409 -> conflict(subject + "状态已变化，请刷新后重试");
        default -> unavailable(subject + "服务暂时无法访问，请稍后重试");
        };
    }

    static boolean permanent(FeignException ex) {
        return ex.status() == 400 || ex.status() == 404 || ex.status() == 409 || ex.status() == 422;
    }
}
