package com.hypergryph.arknights.gm;

import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import java.util.Map;

@RestController
@RequestMapping("/admin/gm")
public class GrantController {
    private static boolean local(HttpServletRequest req, String key) {
        String ip = req.getRemoteAddr();
        return ("127.0.0.1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip) || "::1".equals(ip)) && authorized(key);
    }

    public static boolean authorized(String key) {
        String expected = ArknightsApplication.serverConfig.getJSONObject("server").getString("GMKey");
        return expected != null && !expected.isBlank() && expected.equals(key);
    }

    @GetMapping("/catalog")
    public Object catalog(HttpServletRequest request, @RequestHeader(value="GMKey",required=false) String key) {
        if (!local(request, key)) return GrantService.error(403, "请检查本机 GM 设置");
        return Map.of("code", 200, "version", 1, "items", Rewards.catalog());
    }

    @GetMapping("/bundles")
    public Object bundles(HttpServletRequest request, @RequestHeader(value="GMKey",required=false) String key) {
        if (!local(request, key)) return GrantService.error(403, "请检查本机 GM 设置");
        return Map.of("code", 200, "bundles", BundleCatalog.all());
    }

    @PostMapping("/bundle")
    public JSONObject bundle(HttpServletRequest request, @RequestHeader(value="GMKey",required=false) String key,
                             @RequestParam("uid") long uid, @RequestParam("itemId") String id,
                             @RequestParam("count") int count, @RequestParam("requestId") String requestId) {
        if (!local(request, key)) return GrantService.error(403, "请检查本机 GM 设置");
        if (count != 1) return GrantService.error(400, "每次只能发放一份礼包");
        return GrantService.grantBundle(uid, id, requestId);
    }

    @GetMapping("/operators")
    public JSONObject operators(HttpServletRequest request, @RequestHeader(value="GMKey",required=false) String key,
                                @RequestParam("uid") long uid) {
        if (!local(request, key)) return GrantService.error(403, "请检查本机 GM 设置");
        return GrantService.operators(uid, null);
    }

    @PostMapping("/operator")
    public JSONObject editOperator(HttpServletRequest request, @RequestHeader(value="GMKey",required=false) String key,
                                   @RequestParam("uid") long uid, @RequestBody JSONObject edit) {
        if (!local(request, key)) return GrantService.error(403, "请检查本机 GM 设置");
        return GrantService.operators(uid, edit);
    }

    @GetMapping("/players")
    public Object players(HttpServletRequest request, @RequestHeader(value="GMKey",required=false) String key) {
        if (!local(request, key)) return GrantService.error(403, "请检查本机 GM 设置");
        return Map.of("code", 200, "players", GrantService.db().queryForList("""
            SELECT uid, JSON_UNQUOTE(JSON_EXTRACT(`user`,'$.status.nickName')) AS nickname
            FROM account WHERE ban=0 AND JSON_TYPE(JSON_EXTRACT(`user`,'$.status'))='OBJECT'
            ORDER BY uid
            """));
    }

    @GetMapping("/history")
    public Object history(HttpServletRequest request, @RequestHeader(value="GMKey",required=false) String key,
                          @RequestParam("uid") int uid) {
        if (!local(request, key)) return GrantService.error(403, "请检查本机 GM 设置");
        GrantService.SAVES.lock();
        try {
            GrantService.init();
            var history = GrantService.db().queryForList("""
                SELECT request_id AS requestId, item_id AS itemId, kind, amount,
                       DATE_FORMAT(created_at,'%m-%d %H:%i:%s') AS created, sent_at IS NOT NULL AS sent
                FROM localak_grant WHERE uid=? AND kind <> 'OPERATOR_EDIT' ORDER BY seq DESC LIMIT 20
                """, uid);
            for (var row : history) {
                String id = (String) row.get("itemId");
                if ("BUNDLE".equals(row.get("kind"))) {
                    var bundle = BundleCatalog.find(id);
                    if (bundle != null) row.put("name", bundle.name());
                } else {
                    var reward = Rewards.lookup(id);
                    if (reward != null) row.put("name", reward.name());
                }
            }
            return Map.of("code", 200, "history", history);
        } finally { GrantService.SAVES.unlock(); }
    }

    @PostMapping("/grant")
    public JSONObject grant(HttpServletRequest request, @RequestHeader(value="GMKey",required=false) String key,
                            @RequestParam("uid") long uid, @RequestParam("itemId") String id,
                            @RequestParam("count") int count, @RequestParam("requestId") String requestId) {
        if (!local(request, key)) return GrantService.error(403, "请检查本机 GM 设置");
        return GrantService.grant(uid, id, null, count, requestId, false);
    }
}
