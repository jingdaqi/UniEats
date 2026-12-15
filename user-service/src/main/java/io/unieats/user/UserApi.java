package io.unieats.user;

import java.util.*;
import io.unieats.common.Actor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
public class UserApi {
    private final Users users;
    private final JdbcTemplate db;
    private final RestClient wechat;
    private final String appId, appSecret;

    UserApi(Users users, JdbcTemplate db, RestClient.Builder builder, @Value("${WX_APP_ID:}") String appId,
            @Value("${WX_APP_SECRET:}") String appSecret) {
        this.users = users;
        this.db = db;
        this.appId = appId;
        this.appSecret = appSecret;
        this.wechat = builder.baseUrl("https://api.weixin.qq.com").build();
    }

    @PostMapping("/api/auth/login")
    Users.Session login(@RequestBody Users.Login form) {
        return users.login(form);
    }

    @PostMapping("/api/auth/register")
    Users.Session register(@RequestBody Users.AccountForm form) {
        return users.register(form);
    }

    record Code(String code) {
    }

    @PostMapping("/api/auth/wechat")
    Users.Session wechat(@RequestBody Code input) {
        return users.wechat(exchangeCode(input));
    }

    private String exchangeCode(Code input) {
        if (appId.isBlank() || appSecret.isBlank())
            throw new ResponseStatusException(SERVICE_UNAVAILABLE, "尚未配置微信小程序登录");
        String code = Users.field(input.code(), 256, "微信登录凭证");
        String reply;
        try {
            reply = wechat.get()
                    .uri(b -> b.path("/sns/jscode2session").queryParam("appid", "{appid}")
                            .queryParam("secret", "{secret}").queryParam("js_code", "{code}")
                            .queryParam("grant_type", "authorization_code").build(appId, appSecret, code))
                    .retrieve().body(String.class);
        } catch (RestClientException ex) {
            throw new ResponseStatusException(BAD_GATEWAY, "微信登录服务暂不可用");
        }
        String id;
        try {
            id = new com.fasterxml.jackson.databind.ObjectMapper().readTree(reply).path("openid").asText("");
        } catch (Exception ex) {
            throw new ResponseStatusException(BAD_GATEWAY, "微信服务响应异常");
        }
        if (id.isBlank())
            throw new ResponseStatusException(UNAUTHORIZED, "微信登录凭证无效，请重试");
        return id;
    }

    @PostMapping("/api/user/wechat-bind")
    Map<String, Boolean> bind(@RequestBody Code input) {
        long userId = Actor.require("STUDENT").id();
        String id = exchangeCode(input);
        try {
            int matched = db.update(
                    "UPDATE ue_account SET wx_openid=? WHERE id=? AND enabled=TRUE AND (wx_openid IS NULL OR wx_openid=?)",
                    id, userId, id);
            if (matched == 0)
                throw new ResponseStatusException(CONFLICT, "当前账户已绑定其他微信身份");
        } catch (org.springframework.dao.DuplicateKeyException ex) {
            throw new ResponseStatusException(CONFLICT, "此微信身份已关联其他账号");
        }
        return Map.of("bound", true);
    }

    @GetMapping("/internal/users/{id}/openid")
    Map<String, String> openid(@PathVariable long id) {
        var items = db.queryForList(
                "SELECT wx_openid FROM ue_account WHERE id=? AND enabled=TRUE AND wx_openid IS NOT NULL",
                String.class, id);
        if (items.isEmpty())
            throw new ResponseStatusException(CONFLICT, "请使用微信小程序登录后发起支付");
        return Map.of("openid", items.get(0));
    }

    @GetMapping("/api/user/employees")
    List<Users.User> employees() {
        return users.employees();
    }

    @PostMapping("/api/user/employees")
    Users.User add(@RequestBody Users.AccountForm form) {
        return users.addEmployee(form);
    }

    @PutMapping("/api/user/employees/{id}")
    Users.User update(@PathVariable long id, @RequestBody Users.AccountForm form) {
        return users.updateEmployee(id, form);
    }

    @Bean
    ApplicationRunner seed(@Value("${DEMO_ACCOUNTS:false}") boolean demo,
            @Value("${BOOTSTRAP_OWNER_PASSWORD:}") String password,
            @Value("${BOOTSTRAP_SECOND_OWNER_PASSWORD:}") String secondPassword) {
        return args -> {
            if (demo) {
                users.seed("student", "UniEats123!", "林同学", "STUDENT", 0, false);
                users.seed("merchant", "UniEats123!", "一号档口负责人", "MERCHANT", 1, true);
                users.seed("merchant2", "UniEats123!", "二号档口负责人", "MERCHANT", 2, true);
            }
            if (!password.isBlank())
                users.seed("owner", password, "一号档口负责人", "MERCHANT", 1, true);
            if (!secondPassword.isBlank())
                users.seed("owner2", secondPassword, "二号档口负责人", "MERCHANT", 2, true);
        };
    }
}
