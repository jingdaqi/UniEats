package io.unieats.user;

import io.unieats.common.Actor;
import java.sql.Statement;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
public class Addresses {
    record Form(String name, String phone, String detail, Double latitude, Double longitude, Boolean isDefault) {
    }

    record Address(long id, String name, String phone, String detail, double latitude, double longitude,
            boolean isDefault) {
    }

    private final JdbcTemplate db;
    private static final RowMapper<Address> ADDRESS = (r, i) -> new Address(r.getLong("id"), r.getString("recipient"),
            r.getString("phone"), r.getString("detail"), r.getDouble("latitude"), r.getDouble("longitude"),
            r.getBoolean("is_default"));

    Addresses(JdbcTemplate db) {
        this.db = db;
    }

    @GetMapping("/api/user/addresses")
    List<Address> list() {
        return db.query("SELECT * FROM ue_address WHERE user_id=? ORDER BY is_default DESC,id", ADDRESS,
                Actor.require("STUDENT").id());
    }

    @GetMapping("/internal/users/{userId}/addresses/{id}")
    Address lookup(@PathVariable long userId, @PathVariable long id) {
        return db.query("SELECT * FROM ue_address WHERE user_id=? AND id=?", ADDRESS, userId, id).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "地址不存在"));
    }

    @PostMapping("/api/user/addresses")
    @Transactional
    public Address create(@RequestBody Form f) {
        return write(null, f);
    }

    @PutMapping("/api/user/addresses/{id}")
    @Transactional
    public Address update(@PathVariable long id, @RequestBody Form f) {
        return write(id, f);
    }

    private long lockOwner() {
        long userId = Actor.require("STUDENT").id();
        db.queryForObject("SELECT id FROM ue_account WHERE id=? FOR UPDATE", Long.class, userId);
        return userId;
    }

    private Address write(Long id, Form f) {
        long userId = lockOwner();
        boolean wasDefault = id != null && lookup(userId, id).isDefault();
        String name = Users.field(f.name(), 80, "收货人"), phone = Users.field(f.phone(), 32, "电话"),
                detail = Users.field(f.detail(), 255, "地址");
        if (!phone.matches("[+0-9 ()-]{6,32}") || f.latitude() == null || f.longitude() == null
                || !Double.isFinite(f.latitude()) || !Double.isFinite(f.longitude()) || Math.abs(f.latitude()) > 90
                || Math.abs(f.longitude()) > 180)
            throw new ResponseStatusException(BAD_REQUEST, "请输入有效电话和经纬度");
        boolean first = db.queryForObject("SELECT COUNT(*) FROM ue_address WHERE user_id=?", Long.class, userId) == 0;
        boolean primary = first || wasDefault || Boolean.TRUE.equals(f.isDefault());
        if (primary && !first)
            db.update("UPDATE ue_address SET is_default=FALSE WHERE user_id=?", userId);
        if (id == null) {
            var key = new GeneratedKeyHolder();
            db.update(c -> {
                var s = c.prepareStatement(
                        "INSERT INTO ue_address(user_id,recipient,phone,detail,latitude,longitude,is_default) VALUES(?,?,?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS);
                s.setLong(1, userId);
                s.setString(2, name);
                s.setString(3, phone);
                s.setString(4, detail);
                s.setDouble(5, f.latitude());
                s.setDouble(6, f.longitude());
                s.setBoolean(7, primary);
                return s;
            }, key);
            id = key.getKey().longValue();
        } else
            db.update(
                    "UPDATE ue_address SET recipient=?,phone=?,detail=?,latitude=?,longitude=?,is_default=? WHERE id=? AND user_id=?",
                    name, phone, detail, f.latitude(), f.longitude(), primary, id, userId);
        return lookup(userId, id);
    }

    @DeleteMapping("/api/user/addresses/{id}")
    @Transactional
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable long id) {
        long userId = lockOwner();
        var address = lookup(userId, id);
        db.update("DELETE FROM ue_address WHERE user_id=? AND id=?", userId, id);
        if (address.isDefault()) {
            var first = db.queryForList("SELECT id FROM ue_address WHERE user_id=? ORDER BY id LIMIT 1", Long.class,
                    userId);
            if (!first.isEmpty())
                db.update("UPDATE ue_address SET is_default=TRUE WHERE id=?", first.get(0));
        }
    }
}
