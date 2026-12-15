package io.unieats.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.unieats.common.Actor;
import java.time.Duration;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
public class Notifications {
    public record Event(String eventId, long shopId, long userId, String orderId, String kind, String status,
            boolean toMerchant, boolean toStudent) {
    }

    static final String CHANNEL = "unieats:notifications";
    static final String TICKET = "unieats:ws:ticket:";
    private final StringRedisTemplate redis;
    private final JdbcTemplate db;
    private final ObjectMapper json;

    Notifications(StringRedisTemplate redis, JdbcTemplate db, ObjectMapper json) {
        this.redis = redis;
        this.db = db;
        this.json = json;
    }

    @PostMapping("/api/notifications/ticket")
    Map<String, String> ticket() {
        Actor actor = Actor.current();
        String ticket = UUID.randomUUID().toString();
        redis.opsForValue().set(TICKET + ticket, actor.role() + "/" + actor.id() + "/" + actor.shopId(),
                Duration.ofSeconds(30));
        return Map.of("ticket", ticket);
    }

    @GetMapping("/api/notifications/inbox")
    List<Event> inbox() {
        Actor actor = Actor.current();
        boolean merchant = actor.role().equals("MERCHANT");
        String filter = merchant ? "shop_id=? AND merchant_visible=TRUE" : "user_id=? AND student_visible=TRUE";
        return db.query("SELECT payload FROM ue_notice WHERE " + filter + " ORDER BY id DESC LIMIT 50",
                (r, i) -> read(r.getString(1)), merchant ? actor.shopId() : actor.id());
    }

    @PostMapping("/internal/notifications")
    @ResponseStatus(NO_CONTENT)
    void accept(@RequestBody Event event) throws Exception {
        if (event.eventId() == null || event.eventId().length() > 128 || event.eventId().isBlank()
                || event.orderId() == null || event.orderId().length() > 128 || event.shopId() <= 0
                || event.userId() <= 0 || event.kind() == null || event.kind().length() > 100
                || event.status() == null || event.status().length() > 100)
            throw new ResponseStatusException(BAD_REQUEST, "消息无效");
        String body = json.writeValueAsString(event);
        try {
            db.update(
                    "INSERT INTO ue_notice(event_id,shop_id,user_id,merchant_visible,student_visible,payload) VALUES(?,?,?,?,?,?)",
                    event.eventId(), event.shopId(), event.userId(), event.toMerchant(), event.toStudent(), body);
        } catch (DuplicateKeyException duplicate) {
            String saved = db.queryForObject("SELECT payload FROM ue_notice WHERE event_id=?", String.class,
                    event.eventId());
            if (!event.equals(read(saved)))
                throw new ResponseStatusException(CONFLICT, "消息编号冲突");
        }
        // Re-publish on retry if the first insert succeeded while Redis was unavailable.
        redis.convertAndSend(CHANNEL, body);
    }

    Event read(String jsonText) {
        try {
            return json.readValue(jsonText, Event.class);
        } catch (Exception ex) {
            throw new IllegalStateException("无效通知格式", ex);
        }
    }
}
