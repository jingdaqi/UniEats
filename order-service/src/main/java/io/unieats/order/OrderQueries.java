package io.unieats.order;

import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface OrderQueries {
    record Preview(String id, long shopId, long userId, long totalCents, String status, long createdMs) {
    }

    record Day(long dayNumber, long revenueCents, long orders, long completed) {
    }

    record Customers(long dayNumber, long newCustomers) {
    }

    record Popular(String name, long quantity) {
    }

    record StatusCount(String status, long quantity) {
    }

    String FILTER = """
            FROM food_order
            <where>
              <choose><when test="merchant">shop_id=#{owner}</when><otherwise>user_id=#{owner}</otherwise></choose>
              <if test="state != null"> AND status=#{state} </if>
              <if test="keyword != null"> AND (id=#{keyword} OR phone=#{keyword}) </if>
            </where>
            """;

    @Select("<script>SELECT id,shop_id,user_id,total_cents,status,created_ms " + FILTER
            + " ORDER BY created_ms DESC,id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<Preview> list(@Param("merchant") boolean merchant, @Param("owner") long owner, @Param("state") String state,
            @Param("keyword") String keyword, @Param("limit") int limit, @Param("offset") long offset);

    @Select("<script>SELECT COUNT(*) " + FILTER + "</script>")
    long count(@Param("merchant") boolean merchant, @Param("owner") long owner, @Param("state") String state,
            @Param("keyword") String keyword);

    // All business days are campus-local, Asia/Shanghai (UTC+8).
    @Select("""
            SELECT FLOOR((created_ms+28800000)/86400000.0) day_number,
              COALESCE(SUM(CASE WHEN status='COMPLETED' THEN total_cents ELSE 0 END),0) revenue_cents,
              COUNT(*) orders,COUNT(CASE WHEN status='COMPLETED' THEN 1 END) completed FROM food_order
            WHERE shop_id=#{shop} AND created_ms>=#{start} AND created_ms<#{end}
            GROUP BY FLOOR((created_ms+28800000)/86400000.0)
            """)
    List<Day> days(@Param("shop") long shop, @Param("start") long start, @Param("end") long end);

    @Select("""
            SELECT FLOOR((first_ms+28800000)/86400000.0) day_number,COUNT(*) new_customers
            FROM (SELECT user_id,MIN(created_ms) first_ms FROM food_order WHERE shop_id=#{shop} GROUP BY user_id) cohort
            WHERE first_ms>=#{start} AND first_ms<#{end} GROUP BY FLOOR((first_ms+28800000)/86400000.0)
            """)
    List<Customers> customers(@Param("shop") long shop, @Param("start") long start, @Param("end") long end);

    @Select("""
            SELECT i.item_name,SUM(i.quantity) quantity FROM food_order o JOIN order_item i ON i.order_id=o.id
            WHERE o.shop_id=#{shop} AND o.status='COMPLETED' AND o.created_ms>=#{start} AND o.created_ms<#{end}
            GROUP BY i.item_id,i.item_name ORDER BY SUM(i.quantity) DESC,i.item_name,i.item_id LIMIT 10
            """)
    List<Popular> top(@Param("shop") long shop, @Param("start") long start, @Param("end") long end);

    @Select("""
            SELECT status,COUNT(*) quantity FROM food_order WHERE shop_id=#{shop} AND created_ms>=#{start} AND created_ms<#{end}
            GROUP BY status
            """)
    List<StatusCount> statuses(@Param("shop") long shop, @Param("start") long start, @Param("end") long end);
}
