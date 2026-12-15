package io.unieats.order;

import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import static io.unieats.order.OrderErrors.*;
import static io.unieats.order.OrderQueries.*;

@Service
class Reports {
    record Daily(String date, long revenueCents, long orders, long completed, long newCustomers) {
    }

    record Totals(long revenueCents, long orders, long completed, long newCustomers, long averageCents,
            double completionRate) {
    }

    record Report(Totals summary, List<Daily> days, List<Popular> top, Map<String, Long> statuses) {
    }

    private static final ZoneId CAMPUS = ZoneId.of("Asia/Shanghai");
    private final OrderQueries queries;

    Reports(OrderQueries queries) {
        this.queries = queries;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Report forShop(long shop, int days) {
        if (days < 1 || days > 90)
            throw bad("统计天数应在 1 到 90 之间");
        LocalDate until = LocalDate.now(CAMPUS).plusDays(1), from = until.minusDays(days);
        long start = from.atStartOfDay(CAMPUS).toInstant().toEpochMilli();
        long end = until.atStartOfDay(CAMPUS).toInstant().toEpochMilli();
        Map<Long, Day> values = queries.days(shop, start, end).stream()
                .collect(Collectors.toMap(Day::dayNumber, d -> d));
        Map<Long, Long> counts = queries.customers(shop, start, end).stream()
                .collect(Collectors.toMap(Customers::dayNumber, Customers::newCustomers));
        List<Daily> trend = new ArrayList<>();
        long revenue = 0, orders = 0, completed = 0, customers = 0;
        for (LocalDate date = from; date.isBefore(until); date = date.plusDays(1)) {
            long day = date.toEpochDay();
            Day d = values.getOrDefault(day, new Day(day, 0, 0, 0));
            long n = counts.getOrDefault(day, 0L);
            trend.add(new Daily(date.toString(), d.revenueCents(), d.orders(), d.completed(), n));
            revenue += d.revenueCents();
            orders += d.orders();
            completed += d.completed();
            customers += n;
        }
        Map<String, Long> statuses = new TreeMap<>();
        OrderLifecycle.STATES.forEach(s -> statuses.put(s, 0L));
        queries.statuses(shop, start, end).forEach(s -> statuses.put(s.status(), s.quantity()));
        return new Report(
                new Totals(revenue, orders, completed, customers,
                        completed == 0 ? 0 : Math.round((double) revenue / completed),
                        orders == 0 ? 0 : (double) completed / orders),
                trend, queries.top(shop, start, end), statuses);
    }
}
