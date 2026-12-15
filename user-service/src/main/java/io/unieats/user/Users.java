package io.unieats.user;

import io.unieats.common.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
public class Users {
    record User(long id, String username, String name, String role, long shopId, boolean enabled) {
    }

    record Login(String username, String password) {
    }

    record AccountForm(String username, String password, String name, Boolean enabled) {
    }

    record Session(String token, User user) {
    }

    private final JdbcTemplate db;
    private final Tokens tokens;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    private final String dummy = passwords.encode(UUID.randomUUID().toString());

    Users(JdbcTemplate db, Tokens tokens) {
        this.db = db;
        this.tokens = tokens;
    }

    static String field(String val, int max, String label) {
        if (val == null || val.isBlank() || val.strip().length() > max)
            throw new ResponseStatusException(BAD_REQUEST, label + "无效");
        return val.strip();
    }

    private static String username(String value) {
        var name = field(value, 60, "用户名").toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9][a-z0-9._-]{2,59}"))
            throw new ResponseStatusException(BAD_REQUEST, "用户名需为 3–60 位字母、数字或 ._-");
        return name;
    }

    static void validatePassword(String password) {
        if (password == null || password.length() < 8
                || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
            throw new ResponseStatusException(BAD_REQUEST, "密码长度应为 8 至 72 字节");
    }

    private static final org.springframework.jdbc.core.RowMapper<User> USER = (r, n) -> new User(r.getLong("id"),
            r.getString("username"), r.getString("display_name"), r.getString("account_role"), r.getLong("shop_id"),
            r.getBoolean("enabled"));

    private User byUsername(String name) {
        return db.queryForObject("SELECT * FROM ue_account WHERE username=?", USER, name);
    }

    private Session session(User u) {
        if (!u.enabled())
            throw new ResponseStatusException(UNAUTHORIZED, "账户已停用");
        return new Session(tokens.issue(new Actor(u.id(), u.role(), u.shopId())), u);
    }

    Session login(Login input) {
        String name = username(input.username());
        var hashes = db.query("SELECT password_hash FROM ue_account WHERE username=?", (r, i) -> r.getString(1),
                name);
        var hash = hashes.isEmpty() || hashes.get(0) == null ? dummy : hashes.get(0);
        if (input.password() == null || input.password().length() > 100 || !passwords.matches(input.password(), hash))
            throw new ResponseStatusException(UNAUTHORIZED, "用户名或密码错误");
        return session(byUsername(name));
    }

    User create(AccountForm form, String role, long shop, boolean owner) {
        var name = username(form.username());
        validatePassword(form.password());
        try {
            db.update(
                    "INSERT INTO ue_account(username,password_hash,display_name,account_role,shop_id,owner_account) VALUES(?,?,?,?,?,?)",
                    name, passwords.encode(form.password()), field(form.name(), 80, "姓名"), role, shop, owner);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw new ResponseStatusException(CONFLICT, "该用户名已存在");
        }
        return byUsername(name);
    }

    @Transactional
    public Session register(AccountForm form) {
        return session(create(form, "STUDENT", 0, false));
    }

    Session wechat(String openid) {
        var users = db.query("SELECT * FROM ue_account WHERE wx_openid=?", USER, openid);
        if (users.isEmpty()) {
            try {
                db.update(
                        "INSERT INTO ue_account(username,display_name,account_role,wx_openid) VALUES(?,?,'STUDENT',?)",
                        "wx_" + UUID.randomUUID(), "微信用户", openid);
            } catch (org.springframework.dao.DuplicateKeyException concurrentLogin) {
                /* Another login created the same identity. */ }
            users = db.query("SELECT * FROM ue_account WHERE wx_openid=?", USER, openid);
        }
        return session(users.get(0));
    }

    private Actor owner() {
        var actor = Actor.require("MERCHANT");
        var owners = db.queryForObject(
                "SELECT COUNT(*) FROM ue_account WHERE id=? AND shop_id=? AND owner_account=TRUE AND enabled=TRUE",
                Long.class, actor.id(), actor.shopId());
        if (owners == null || owners != 1)
            throw new ResponseStatusException(FORBIDDEN, "需要档口负责人权限");
        return actor;
    }

    List<User> employees() {
        return db.query("SELECT * FROM ue_account WHERE shop_id=? ORDER BY id", USER, owner().shopId());
    }

    User addEmployee(AccountForm form) {
        return create(form, "MERCHANT", owner().shopId(), false);
    }

    @Transactional
    public User updateEmployee(long id, AccountForm form) {
        long shop = owner().shopId();
        var rows = db.query("SELECT * FROM ue_account WHERE id=? AND shop_id=? AND owner_account=FALSE FOR UPDATE",
                USER, id, shop);
        if (rows.isEmpty())
            throw new ResponseStatusException(NOT_FOUND, "未找到可编辑的员工");
        var old = rows.get(0);
        db.update("UPDATE ue_account SET display_name=?,enabled=? WHERE id=?",
                form.name() == null ? old.name() : field(form.name(), 80, "姓名"),
                form.enabled() == null ? old.enabled() : form.enabled(), id);
        if (form.password() != null && !form.password().isBlank()) {
            validatePassword(form.password());
            db.update("UPDATE ue_account SET password_hash=? WHERE id=?", passwords.encode(form.password()), id);
        }
        return byUsername(old.username());
    }

    void seed(String username, String password, String name, String role, long shop, boolean owner) {
        if (!db.query("SELECT id FROM ue_account WHERE username=?", (r, i) -> r.getLong(1), username).isEmpty())
            return;
        create(new AccountForm(username, password, name, true), role, shop, owner);
    }
}
