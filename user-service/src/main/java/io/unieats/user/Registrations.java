package io.unieats.user;

import io.unieats.common.Actor;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

@RestController
public class Registrations {
    private static final ZoneId CAMPUS = ZoneId.of("Asia/Shanghai");
    private final JdbcTemplate db;

    Registrations(JdbcTemplate db) {
        this.db = db;
    }

    record Day(String date, long newUsers, long totalUsers) {
    }

    record Trend(List<Day> days, long totalUsers) {
    }

    @GetMapping("/api/user/registrations")
    @Transactional(readOnly = true)
    public Trend registrations(@RequestParam(defaultValue = "30") int days) {
        Actor.require("MERCHANT");
        if (days < 1 || days > 90)
            throw new ResponseStatusException(BAD_REQUEST, "统计天数应在 1 至 90 天之间");
        var end = LocalDate.now(CAMPUS).plusDays(1);
        var start = end.minusDays(days);
        var begin = Timestamp.from(start.atStartOfDay(CAMPUS).toInstant());
        long total = db.queryForObject(
                "SELECT COUNT(*) FROM ue_account WHERE account_role='STUDENT' AND created_at<?", Long.class, begin);
        Map<LocalDate, Long> counts = new HashMap<>();
        db.query("SELECT created_at FROM ue_account WHERE account_role='STUDENT' AND created_at>=? AND created_at<?",
                (RowCallbackHandler) r -> counts.merge(r.getTimestamp(1).toInstant().atZone(CAMPUS).toLocalDate(), 1L,
                        Long::sum),
                begin, Timestamp.from(end.atStartOfDay(CAMPUS).toInstant()));
        List<Day> rows = new ArrayList<>();
        for (LocalDate date = start; date.isBefore(end); date = date.plusDays(1)) {
            long registered = counts.getOrDefault(date, 0L);
            total += registered;
            rows.add(new Day(date.toString(), registered, total));
        }
        return new Trend(rows, total);
    }
}
