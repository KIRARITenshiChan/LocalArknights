package com.hypergryph.arknights;

import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.core.function.resolveConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ArknightsApplicationTests {

    @Test
    void exampleContainsNoLocalCredentials() {
        JSONObject config = ArknightsApplication.serverConfig;
        assertEquals("", config.getJSONObject("server").getString("GMKey"));
        assertEquals("", config.getJSONObject("database").getString("password"));
        JSONObject mailer = config.getJSONObject("yostar").getJSONObject("mailer");
        assertFalse(mailer.getBooleanValue("enable"));
        assertEquals("", mailer.getString("account"));
        assertEquals("", mailer.getString("password"));
    }

    @Test
    void expandsNetworkEndpointsWithoutChangingTemplate() {
        JSONObject network = ArknightsApplication.serverConfig.getJSONObject("network");
        String version = network.getString("funcVer");
        JSONObject configs = network.getJSONObject("configs");
        JSONObject expanded = resolveConfig.expandConfigs(configs).getJSONObject(version).getJSONObject("network");
        assertEquals("http://127.0.0.1:10029", expanded.getString("gs"));
        assertEquals("http://127.0.0.1:10029/config/prod/official/{0}/version", expanded.getString("hv"));
        assertEquals("{server}:{port}", configs.getJSONObject(version).getJSONObject("network").getString("gs"));
    }

    @Test
    void loadsRuntimeDataWithoutStartingServersOrConnectingToMysql() {
        ArknightsApplication.reloadServerConfig();
        assertNotNull(ArknightsApplication.DefaultSyncData.getJSONObject("troop"));
        assertFalse(ArknightsApplication.characterJson.isEmpty());
        assertFalse(ArknightsApplication.stageTable.isEmpty());
        assertFalse(ArknightsApplication.mainStage.isEmpty());
        assertFalse(ArknightsApplication.itemTable.isEmpty());
        assertFalse(ArknightsApplication.FurniGoodList.isEmpty());
        assertFalse(ArknightsApplication.roguelikeTopicTable.isEmpty());
    }
}
