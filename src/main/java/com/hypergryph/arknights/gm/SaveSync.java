package com.hypergryph.arknights.gm;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;
import com.hypergryph.arknights.core.dao.userDao;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.*;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import javax.servlet.http.*;
import java.util.*;

/**
 * The old controllers read a whole JSON document and later replace it. Locking the
 * UPDATE alone cannot protect these reads. Serialize synchronous save requests
 * until their response has been written. No lock on static files or CDN traffic.
 */
@RestControllerAdvice(basePackages = "com.hypergryph.arknights.game")
public class SaveSync implements ResponseBodyAdvice<JSONObject>, WebMvcConfigurer, HandlerInterceptor {
    private static final String DELIVERY = SaveSync.class.getName() + ".delivery";
    private record Delivery(long uid, long seq) {}

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).order(-100);
    }

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse resp, Object handler) {
        if (handler instanceof org.springframework.web.method.HandlerMethod method) {
            String pkg = method.getBeanType().getPackageName();
            if (pkg.equals("com.hypergryph.arknights.game") || pkg.equals("com.hypergryph.arknights")) {
                GrantService.SAVES.lock();
                req.setAttribute(DELIVERY, Boolean.TRUE);
            }
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest req, HttpServletResponse resp, Object handler, Exception ex) {
        Object mark = req.getAttribute(DELIVERY);
        if (mark == null) return;
        try {
            if (mark instanceof Delivery sent && ex == null && resp.getStatus() == 200) {
                resp.flushBuffer();
                GrantService.delivered(sent.uid, sent.seq);
            }
        } catch (Exception failure) {
            // Absolute values can be sent again. Never re-apply the grant itself.
            ArknightsApplication.LOGGER.warn("[GM] 增量发送状态未确认，将在后续请求重试");
        } finally {
            req.removeAttribute(DELIVERY);
            GrantService.SAVES.unlock();
        }
    }

    @Override
    public boolean supports(MethodParameter method, Class<? extends HttpMessageConverter<?>> converter) {
        return JSONObject.class.equals(method.getParameterType());
    }

    @Override
    public JSONObject beforeBodyWrite(JSONObject body, MethodParameter method, MediaType media,
            Class<? extends HttpMessageConverter<?>> converter, ServerHttpRequest request, ServerHttpResponse response) {
        if (body == null || !(request instanceof ServletServerHttpRequest servlet) ||
                !(response instanceof ServletServerHttpResponse out) || out.getServletResponse().getStatus() != 200 ||
                !(body.get("playerDataDelta") instanceof JSONObject delta) ||
                !(delta.get("modified") instanceof JSONObject modified) || body.containsKey("error") ||
                (body.get("result") instanceof Number n && n.intValue() != 0)) return body;
        HttpServletRequest req = servlet.getServletRequest();
        String secret = req.getHeader("secret");
        if (secret == null || secret.isBlank() || !GrantService.SAVES.isHeldByCurrentThread()) return body;
        try {
            if (!GrantService.hasPending()) return body;
            long uid = userDao.queryUidBySecret(secret);
            if (!GrantService.hasPending(uid) || !com.hypergryph.arknights.core.work.checkAccount.checkAccount(secret)) return body;
            boolean full = "SyncData".equals(method.getMethod().getName()) && body.get("user") instanceof JSONObject;
            if (full) {
                Long seq = GrantService.db().queryForObject("SELECT MAX(seq) FROM localak_grant WHERE uid=? AND sent_at IS NULL", Long.class, uid);
                if (seq != null) req.setAttribute(DELIVERY, new Delivery(uid, seq));
                return body;
            }
            var rows = GrantService.db().queryForList(
                    "SELECT seq,paths FROM localak_grant WHERE uid=? AND sent_at IS NULL ORDER BY seq LIMIT 24", uid);
            if (rows.isEmpty()) return body;
            Set<String> paths = new LinkedHashSet<>();
            for (var row : rows) paths.addAll(JSON.parseArray((String)row.get("paths"), String.class));
            var user = JSON.parseObject(userDao.queryUserJsonByUid(uid));
            JSONObject merged = merge(modified, user, paths, delta.getJSONObject("deleted"));
            if (merged == null) return body;
            delta.put("modified", merged);
            req.setAttribute(DELIVERY, new Delivery(uid, ((Number)rows.get(rows.size()-1).get("seq")).longValue()));
        } catch (RuntimeException ex) {
            ArknightsApplication.LOGGER.warn("[GM] 增量暂未合并，将重试，类型 {}", ex.getClass().getSimpleName());
        }
        return body;
    }

    // Copy just the modified branches. Never mutate an object still shared with another response field.
    static JSONObject merge(JSONObject original, JSONObject latest, Collection<String> paths, JSONObject deleted) {
        JSONObject out = new JSONObject(new LinkedHashMap<>(original));
        for (String path : paths) {
            JSONObject dst = out, src = latest, del = deleted;
            String[] keys = path.split("\\.");
            for (int i = 0; i < keys.length; i++) {
                String key = keys[i];
                if (del != null && del.containsKey(key)) {
                    if (i == keys.length - 1 || !(del.get(key) instanceof JSONObject)) return null;
                    del = del.getJSONObject(key);
                } else del = null;
                if (i == keys.length - 1) {
                    if (src.containsKey(key)) dst.put(key, src.get(key));
                    else if ("inventory".equals(keys[0])) dst.put(key, 0);
                    else return null;
                } else {
                    src = Rewards.object(src, key);
                    if (dst.containsKey(key) && !(dst.get(key) instanceof JSONObject)) return null;
                    JSONObject child = dst.containsKey(key) ?
                            new JSONObject(new LinkedHashMap<>(dst.getJSONObject(key))) : new JSONObject(true);
                    dst.put(key, child);
                    dst = child;
                }
            }
        }
        return out;
    }
}
